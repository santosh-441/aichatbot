/* ============================================================
   API client. Handles JWT, automatic refresh on 401, and the
   small set of endpoints we currently expose.
   ============================================================ */

const TOKEN_KEY = 'chatbot.accessToken';
const REFRESH_KEY = 'chatbot.refreshToken';
const USER_KEY = 'chatbot.username';

export const tokenStore = {
  get access() { return localStorage.getItem(TOKEN_KEY); },
  get refresh() { return localStorage.getItem(REFRESH_KEY); },
  get username() { return localStorage.getItem(USER_KEY); },
  set(access, refresh, username) {
    if (access) localStorage.setItem(TOKEN_KEY, access);
    if (refresh) localStorage.setItem(REFRESH_KEY, refresh);
    if (username) localStorage.setItem(USER_KEY, username);
  },
  clear() {
    localStorage.removeItem(TOKEN_KEY);
    localStorage.removeItem(REFRESH_KEY);
    localStorage.removeItem(USER_KEY);
  },
  isAuthed() { return !!localStorage.getItem(TOKEN_KEY); },
};

// Single-flight refresh — if multiple requests 401 at once we only
// refresh once and replay them with the same new token.
let refreshInFlight = null;

async function attemptRefresh() {
  const refreshToken = tokenStore.refresh;
  if (!refreshToken) throw new Error('No refresh token');

  const res = await fetch('/api/auth/refresh', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ refreshToken }),
  });
  if (!res.ok) throw new Error('Refresh failed');
  const data = await res.json();
  tokenStore.set(data.accessToken, data.refreshToken, tokenStore.username);
  return data.accessToken;
}

async function request(path, { method = 'GET', body, auth = true, retry = true } = {}) {
  const headers = { 'Content-Type': 'application/json' };
  if (auth && tokenStore.access) {
    headers['Authorization'] = `Bearer ${tokenStore.access}`;
  }

  const res = await fetch(path, {
    method,
    headers,
    body: body ? JSON.stringify(body) : undefined,
  });

  if (res.status === 401 && auth && retry && tokenStore.refresh) {
    try {
      if (!refreshInFlight) {
        refreshInFlight = attemptRefresh().finally(() => { refreshInFlight = null; });
      }
      await refreshInFlight;
      return request(path, { method, body, auth, retry: false });
    } catch (e) {
      tokenStore.clear();
      window.location.href = '/login';
      throw new Error('Session expired');
    }
  }

  if (!res.ok) {
    let message = `Request failed (${res.status})`;
    try {
      const data = await res.json();
      message = data.message || data.error || message;
    } catch {
      try { message = (await res.text()) || message; } catch {}
    }
    throw new Error(message);
  }

  if (res.status === 204) return null;
  return res.json();
}

/* ----------------------------- Auth ------------------------------ */
export async function register(username, password) {
  const data = await request('/api/auth/register', {
    method: 'POST',
    body: { username, password },
    auth: false,
  });
  tokenStore.set(data.accessToken, data.refreshToken, username);
  return data;
}

export async function login(username, password) {
  const data = await request('/api/auth/login', {
    method: 'POST',
    body: { username, password },
    auth: false,
  });
  tokenStore.set(data.accessToken, data.refreshToken, username);
  return data;
}

export async function logout() {
  const refreshToken = tokenStore.refresh;
  try {
    if (refreshToken) {
      await request('/api/auth/logout', {
        method: 'POST',
        body: { refreshToken },
        auth: false,
      });
    }
  } catch {
    /* ignore — we're logging out either way */
  }
  tokenStore.clear();
}

/* ----------------------------- Chat ------------------------------ */
export async function listConversations() {
  return request('/api/chat/conversations');
}

export async function getConversation(id) {
  return request(`/api/chat/conversations/${id}`);
}

export async function deleteConversation(id) {
  return request(`/api/chat/conversations/${id}`, { method: 'DELETE' });
}

export async function sendMessage(message, conversationId) {
  const start = performance.now();
  const data = await request('/api/chat', {
    method: 'POST',
    body: { message, conversationId: conversationId ?? null },
  });
  return { ...data, clientLatency: Math.round(performance.now() - start) };
}

/**
 * Streams a chat response. Three modes:
 *   { message, conversationId?, systemPrompt? }      — normal send
 *   { conversationId, regenerate: true }             — regenerate last reply
 *   { conversationId, editMessageId, message }       — edit + re-stream
 */
export function streamMessage(options, handlers) {
  const { onMeta, onSources, onChunk, onDone, onError } = handlers;
  const controller = new AbortController();

  const payload = {
    message: options.message ?? null,
    conversationId: options.conversationId ?? null,
    systemPrompt: options.systemPrompt ?? null,
    useRag: options.useRag ?? null,
    regenerate: options.regenerate ?? false,
    editMessageId: options.editMessageId ?? null,
  };

  (async () => {
    try {
      let res = await fetch('/api/chat/stream', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'Accept': 'text/event-stream',
          ...(tokenStore.access ? { 'Authorization': `Bearer ${tokenStore.access}` } : {}),
        },
        body: JSON.stringify(payload),
        signal: controller.signal,
      });

      if (res.status === 401 && tokenStore.refresh) {
        try {
          if (!refreshInFlight) {
            refreshInFlight = attemptRefresh().finally(() => { refreshInFlight = null; });
          }
          await refreshInFlight;
          res = await fetch('/api/chat/stream', {
            method: 'POST',
            headers: {
              'Content-Type': 'application/json',
              'Accept': 'text/event-stream',
              'Authorization': `Bearer ${tokenStore.access}`,
            },
            body: JSON.stringify(payload),
            signal: controller.signal,
          });
        } catch {
          tokenStore.clear();
          window.location.href = '/login';
          return;
        }
      }

      if (!res.ok) throw new Error(`Stream failed (${res.status})`);

      const reader = res.body.getReader();
      const decoder = new TextDecoder('utf-8');
      let buffer = '';

      while (true) {
        const { value, done } = await reader.read();
        if (done) break;
        buffer += decoder.decode(value, { stream: true });
        let idx;
        while ((idx = buffer.indexOf('\n\n')) !== -1) {
          const rawEvent = buffer.slice(0, idx);
          buffer = buffer.slice(idx + 2);
          parseAndDispatch(rawEvent, { onMeta, onSources, onChunk, onDone, onError });
        }
      }
    } catch (err) {
      if (err.name === 'AbortError') return;
      onError?.(err);
    }
  })();

  return controller;
}

function parseAndDispatch(rawEvent, { onMeta, onSources, onChunk, onDone, onError }) {
  const lines = rawEvent.split('\n');
  let eventName = 'message';
  let dataStr = '';
  for (const line of lines) {
    if (line.startsWith('event:')) eventName = line.slice(6).trim();
    else if (line.startsWith('data:')) dataStr += line.slice(5).trim();
  }
  if (!dataStr) return;

  let data;
  try { data = JSON.parse(dataStr); }
  catch { onError?.(new Error('Bad SSE payload: ' + dataStr)); return; }

  if (eventName === 'meta') onMeta?.(data);
  else if (eventName === 'sources') onSources?.(data.sources || []);
  else if (eventName === 'chunk') onChunk?.(data.content);
  else if (eventName === 'done') onDone?.(data);
  else if (eventName === 'error') onError?.(new Error(data.message || 'stream error'));
}


/* ----------------------------- Documents (RAG) ------------------------------ */
export async function listDocuments() {
  return request('/api/documents');
}

export async function deleteDocument(id) {
  return request(`/api/documents/${id}`, { method: 'DELETE' });
}

/**
 * Upload a document. Uses fetch directly because we need multipart/form-data, not JSON.
 */
export async function uploadDocument(file) {
  const formData = new FormData();
  formData.append('file', file);

  let res = await fetch('/api/documents/upload', {
    method: 'POST',
    headers: {
      ...(tokenStore.access ? { 'Authorization': `Bearer ${tokenStore.access}` } : {}),
      // NOTE: do NOT set Content-Type — the browser sets it with the multipart boundary
    },
    body: formData,
  });

  if (res.status === 401 && tokenStore.refresh) {
    try {
      if (!refreshInFlight) {
        refreshInFlight = attemptRefresh().finally(() => { refreshInFlight = null; });
      }
      await refreshInFlight;
      res = await fetch('/api/documents/upload', {
        method: 'POST',
        headers: { 'Authorization': `Bearer ${tokenStore.access}` },
        body: formData,
      });
    } catch {
      tokenStore.clear();
      window.location.href = '/login';
      throw new Error('Session expired');
    }
  }

  if (!res.ok) {
    let message = `Upload failed (${res.status})`;
    try { const d = await res.json(); message = d.message || d.error || message; } catch {}
    throw new Error(message);
  }
  return res.json();
}