import { useEffect, useRef, useState, useCallback } from 'react';
import { useNavigate } from 'react-router-dom';
import { motion, AnimatePresence } from 'framer-motion';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';
import DocumentsPanel from '../components/DocumentsPanel.jsx';
import {
  logout, tokenStore,
  listConversations, getConversation, deleteConversation,
  streamMessage,
} from '../lib/api';
import './ChatPage.css';

const PROMPTS = [
  'Explain JWT vs session auth in two sentences.',
  'Give me a Postgres query to find users without refresh tokens.',
  'What does ddl-auto=update actually do under the hood?',
  'Roast my Spring Boot project.',
];

const PERSONA_PRESETS = [
  {
    name: 'Java Tutor',
    body: 'You are a senior Java engineer who teaches by example. Always show working code first, then explain it in 2–3 short sentences. Prefer modern Java (records, pattern matching, var). No filler.',
  },
  {
    name: 'JSON Only',
    body: 'You ALWAYS reply with a single valid JSON object and nothing else. No markdown, no prose, no preamble. If asked for something that doesn\'t fit JSON, return { "error": "describe the problem" }.',
  },
  {
    name: 'Roast Mode',
    body: 'You are a brutally honest senior engineer doing a code review. Find every issue. Be funny but useful. Never say "good job".',
  },
  {
    name: 'Shakespeare',
    body: 'Thou shalt reply only in flowery, dramatic Early Modern English, as a 17th-century Shakespearean actor. Use thee, thou, doth, hath. Be theatrical.',
  },
];

export default function ChatPage() {
  const navigate = useNavigate();
  const username = tokenStore.username || 'operator';

  /* ---------- All hooks must be INSIDE the component ---------- */
  const [conversations, setConversations] = useState([]);
  const [activeId, setActiveId] = useState(null);
  const [messages, setMessages] = useState([]);
  const [input, setInput] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(null);
  const [loadingHistory, setLoadingHistory] = useState(false);

  const [pendingSystemPrompt, setPendingSystemPrompt] = useState('');
  const [activeSystemPrompt, setActiveSystemPrompt] = useState(null);
  const [showPersona, setShowPersona] = useState(false);

  const [pendingUseRag, setPendingUseRag] = useState(false);
  const [activeUseRag, setActiveUseRag] = useState(false);

  const [editingId, setEditingId] = useState(null);
  const [editingDraft, setEditingDraft] = useState('');

  const scrollerRef = useRef(null);
  const taRef = useRef(null);
  const streamControllerRef = useRef(null);

  /* ---------- load sidebar on mount ---------- */
  const refreshList = useCallback(async () => {
    try {
      const list = await listConversations();
      setConversations(list);
      return list;
    } catch (err) {
      setError(err.message);
      return [];
    }
  }, []);

  useEffect(() => { refreshList(); }, [refreshList]);

  /* ---------- load messages when activeId changes ---------- */
  useEffect(() => {
    if (!activeId) {
      setMessages([]);
      setActiveSystemPrompt(null);
      setActiveUseRag(false);
      return;
    }
    let cancelled = false;
    setLoadingHistory(true);
    getConversation(activeId)
      .then((detail) => {
        if (cancelled) return;
        setActiveSystemPrompt(detail.systemPrompt || null);
        setActiveUseRag(!!detail.useRag);
        setMessages(detail.messages.map((m) => ({
          id: m.id,
          role: m.role,
          content: m.content,
          ts: new Date(m.createdAt).getTime(),
        })));
      })
      .catch((err) => !cancelled && setError(err.message))
      .finally(() => !cancelled && setLoadingHistory(false));
    return () => { cancelled = true; };
  }, [activeId]);

  /* ---------- auto-scroll ---------- */
  useEffect(() => {
    const el = scrollerRef.current;
    if (el) el.scrollTo({ top: el.scrollHeight, behavior: 'smooth' });
  }, [messages, busy, loadingHistory]);

  /* ---------- auto-grow textarea ---------- */
  useEffect(() => {
    const ta = taRef.current;
    if (!ta) return;
    ta.style.height = 'auto';
    ta.style.height = Math.min(ta.scrollHeight, 200) + 'px';
  }, [input]);

  /* ---------- send a message (streaming) ---------- */
  async function send(text) {
    const trimmed = text.trim();
    if (!trimmed || busy) return;
    setError(null);
    setInput('');

    const userMsg = { id: crypto.randomUUID(), role: 'user', content: trimmed, ts: Date.now() };
    const assistantId = crypto.randomUUID();
    const assistantMsg = { id: assistantId, role: 'assistant', content: '', streaming: true, ts: Date.now() };
    setMessages((m) => [...m, userMsg, assistantMsg]);
    setBusy(true);

    let metaInfo = null;
    const startTs = performance.now();

    // System prompt and RAG flag only sent for NEW conversations
    const systemPromptToSend = !activeId ? pendingSystemPrompt : null;
    const useRagToSend = !activeId ? pendingUseRag : null;

    streamControllerRef.current = streamMessage(
      {
        message: trimmed,
        conversationId: activeId,
        systemPrompt: systemPromptToSend,
        useRag: useRagToSend,
      },
      {
        onMeta: (meta) => {
          metaInfo = meta;
          if (!activeId && meta.conversationId) {
            setActiveId(meta.conversationId);
            if (pendingSystemPrompt) {
              setActiveSystemPrompt(pendingSystemPrompt);
              setPendingSystemPrompt('');
            }
            if (pendingUseRag) {
              setActiveUseRag(true);
              setPendingUseRag(false);
            }
          }
        },
        onSources: (sources) => {
          setMessages((m) => m.map((msg) =>
            msg.id === assistantId ? { ...msg, sources } : msg
          ));
        },
        onChunk: (piece) => {
          setMessages((m) => m.map((msg) =>
            msg.id === assistantId ? { ...msg, content: msg.content + piece } : msg
          ));
        },
        onDone: (info) => {
          setMessages((m) => m.map((msg) =>
            msg.id === assistantId
              ? {
                  ...msg,
                  streaming: false,
                  model: metaInfo?.model,
                  durationMs: info?.durationMs,
                  clientLatency: Math.round(performance.now() - startTs),
                }
              : msg
          ));
          setBusy(false);
          streamControllerRef.current = null;
          refreshList();
        },
        onError: (err) => {
          setError(err.message || 'Stream failed');
          setMessages((m) => m.map((msg) =>
            msg.id === assistantId
              ? { ...msg, streaming: false, content: msg.content || '[stream interrupted]' }
              : msg
          ));
          setBusy(false);
          streamControllerRef.current = null;
        },
      }
    );
  }

  function stopStream() {
    if (streamControllerRef.current) {
      streamControllerRef.current.abort();
      streamControllerRef.current = null;
    }
    setBusy(false);
    setMessages((m) => m.map((msg) =>
      msg.streaming ? { ...msg, streaming: false } : msg
    ));
  }

  function startNewChat() {
    if (busy) stopStream();
    setActiveId(null);
    setMessages([]);
    setError(null);
    setPendingSystemPrompt('');
    setActiveSystemPrompt(null);
    setShowPersona(false);
    setPendingUseRag(false);
    setActiveUseRag(false);
    taRef.current?.focus();
  }

  async function handleDelete(id, e) {
    e.stopPropagation();
    if (!confirm('Delete this conversation?')) return;
    try {
      await deleteConversation(id);
      if (id === activeId) {
        setActiveId(null);
        setMessages([]);
      }
      refreshList();
    } catch (err) {
      setError(err.message);
    }
  }

  async function handleLogout() {
    if (busy) stopStream();
    await logout();
    navigate('/login', { replace: true });
  }

  function onKeyDown(e) {
    if (e.key === 'Enter' && !e.shiftKey) {
      e.preventDefault();
      send(input);
    }
  }

  /* ---------- regenerate the last assistant message ---------- */
  function regenerate() {
    if (!activeId || busy) return;
    setError(null);

    // Find the last assistant message in the list
    const lastAssistantIndex = [...messages].reverse().findIndex(m => m.role === 'assistant');
    if (lastAssistantIndex === -1) return;

    const realIndex = messages.length - 1 - lastAssistantIndex;
    const targetId = messages[realIndex].id;

    // Clear its content so the streaming UI starts fresh
    setMessages((m) => m.map((msg, i) =>
      i === realIndex
        ? { ...msg, content: '', streaming: true, sources: undefined,
            model: undefined, durationMs: undefined, clientLatency: undefined }
        : msg
    ));
    setBusy(true);

    let metaInfo = null;
    const startTs = performance.now();

    streamControllerRef.current = streamMessage(
      {
        conversationId: activeId,
        regenerate: true,
      },
      {
        onMeta: (meta) => { metaInfo = meta; },
        onSources: (sources) => {
          setMessages((m) => m.map((msg) =>
            msg.id === targetId ? { ...msg, sources } : msg
          ));
        },
        onChunk: (piece) => {
          setMessages((m) => m.map((msg) =>
            msg.id === targetId ? { ...msg, content: msg.content + piece } : msg
          ));
        },
        onDone: (info) => {
          setMessages((m) => m.map((msg) =>
            msg.id === targetId
              ? {
                  ...msg,
                  streaming: false,
                  model: metaInfo?.model,
                  durationMs: info?.durationMs,
                  clientLatency: Math.round(performance.now() - startTs),
                }
              : msg
          ));
          setBusy(false);
          streamControllerRef.current = null;
          refreshList();
        },
        onError: (err) => {
          setError(err.message || 'Regenerate failed');
          setMessages((m) => m.map((msg) =>
            msg.id === targetId
              ? { ...msg, streaming: false, content: msg.content || '[regen interrupted]' }
              : msg
          ));
          setBusy(false);
          streamControllerRef.current = null;
        },
      }
    );
  }

  /* ---------- edit a user message + re-stream ---------- */
  function submitEdit(editMessageId, newContent) {
    if (!activeId || busy) return;
    const trimmedEdit = newContent.trim();
    if (!trimmedEdit) return;
    setError(null);

    const idx = messages.findIndex(m => m.id === editMessageId);
    if (idx === -1) return;

    const updatedUserMsg = { ...messages[idx], content: trimmedEdit, ts: Date.now() };
    const newAssistantId = crypto.randomUUID();
    const assistantMsg = {
      id: newAssistantId, role: 'assistant', content: '', streaming: true, ts: Date.now(),
    };

    setMessages([...messages.slice(0, idx), updatedUserMsg, assistantMsg]);
    setBusy(true);

    let metaInfo = null;
    const startTs = performance.now();

    streamControllerRef.current = streamMessage(
      { conversationId: activeId, editMessageId, message: trimmedEdit },
      {
        onMeta: (meta) => { metaInfo = meta; },
        onSources: (sources) => {
          setMessages((m) => m.map((msg) =>
            msg.id === newAssistantId ? { ...msg, sources } : msg
          ));
        },
        onChunk: (piece) => {
          setMessages((m) => m.map((msg) =>
            msg.id === newAssistantId ? { ...msg, content: msg.content + piece } : msg
          ));
        },
        onDone: (info) => {
          setMessages((m) => m.map((msg) =>
            msg.id === newAssistantId
              ? {
                  ...msg,
                  streaming: false,
                  model: metaInfo?.model,
                  durationMs: info?.durationMs,
                  clientLatency: Math.round(performance.now() - startTs),
                }
              : msg
          ));
          setBusy(false);
          streamControllerRef.current = null;
          refreshList();
        },
        onError: (err) => {
          setError(err.message || 'Edit failed');
          setMessages((m) => m.map((msg) =>
            msg.id === newAssistantId
              ? { ...msg, streaming: false, content: msg.content || '[edit interrupted]' }
              : msg
          ));
          setBusy(false);
          streamControllerRef.current = null;
        },
      }
    );
  }

  return (
    <motion.div
      className="chat"
      initial={{ opacity: 0 }}
      animate={{ opacity: 1 }}
      transition={{ duration: 0.4 }}
    >
      {/* SIDEBAR */}
      <aside className="sidebar">
        <div className="sidebar__top">
          <div className="chat__brand">
            <span className="marker marker--pulse" />
            <span className="chat__brand-name">SIGNAL</span>
          </div>
          <button className="btn sidebar__new" onClick={startNewChat}>
            <span style={{ marginRight: 6 }}>+</span> NEW CHAT
          </button>
        </div>

        <div className="sidebar__list">
          <div className="sidebar__list-head label-mono">// HISTORY</div>
          {conversations.length === 0 ? (
            <div className="sidebar__empty label-mono">No conversations yet</div>
          ) : (
            <ul>
              {conversations.map((c) => (
                <li
                  key={c.id}
                  className={`sidebar__item ${c.id === activeId ? 'sidebar__item--active' : ''}`}
                  onClick={() => setActiveId(c.id)}
                >
                  <span className="sidebar__item-title">{c.title}</span>
                  <span className="sidebar__item-meta label-mono">
                    {formatRelative(c.updatedAt)}
                  </span>
                  <button
                    className="sidebar__item-del"
                    onClick={(e) => handleDelete(c.id, e)}
                    aria-label="Delete conversation"
                    title="Delete"
                  >
                    ×
                  </button>
                </li>
              ))}
            </ul>
          )}
        </div>

        <DocumentsPanel />

        <div className="sidebar__bottom">
          <div className="sidebar__user">
            <span className="label-mono">SESSION</span>
            <span className="chat__user-name">@{username}</span>
          </div>
          <button className="btn btn--ghost btn--danger sidebar__logout" onClick={handleLogout}>
            END SESSION
          </button>
        </div>
      </aside>

      {/* MAIN */}
      <section className="chat__pane">
        <header className="chat__header">
          <div className="chat__header-title">
            {activeId
              ? <span className="chat__header-conv">{conversations.find(c => c.id === activeId)?.title || 'Conversation'}</span>
              : <span className="chat__header-conv label-mono">// NEW CONVERSATION</span>}
          </div>
          <div className="chat__header-tags">
            {activeUseRag && (
              <div className="chat__rag-tag" title="Retrieval-augmented from your documents">
                <span className="marker" />
                <span className="label-mono label-mono--bright">RAG ACTIVE</span>
              </div>
            )}
            {activeSystemPrompt && (
              <div className="chat__persona-tag" title={activeSystemPrompt}>
                <span className="marker" />
                <span className="label-mono label-mono--bright">PERSONA ACTIVE</span>
              </div>
            )}
          </div>
        </header>

        <main className="chat__main" ref={scrollerRef}>
          <div className="chat__inner">
            {loadingHistory && (
              <div className="thinking">
                <span className="msg__role-tag msg__role-tag--bot">SIGNAL</span>
                <div className="thinking__dots"><span></span><span></span><span></span></div>
                <span className="label-mono thinking__label">LOADING HISTORY</span>
              </div>
            )}

            {!loadingHistory && messages.length === 0 && !activeId && (
              <>
                <RagToggle value={pendingUseRag} onChange={setPendingUseRag} />
                <PersonaPanel
                  open={showPersona}
                  onToggle={() => setShowPersona(s => !s)}
                  value={pendingSystemPrompt}
                  onChange={setPendingSystemPrompt}
                />
                <EmptyState
                  username={username}
                  onPick={(p) => { setInput(p); taRef.current?.focus(); }}
                />
              </>
            )}

            <AnimatePresence initial={false}>
              {messages.map((m, i) => {
                // Compute the index of the LAST assistant message in the list
                let lastAssistantIdx = -1;
                for (let j = messages.length - 1; j >= 0; j--) {
                  if (messages[j].role === 'assistant') {
                    lastAssistantIdx = j;
                    break;
                  }
                }
                return (
                  <MessageBlock
                    key={m.id}
                    message={m}
                    isLastAssistant={i === lastAssistantIdx}
                    isEditing={editingId === m.id}
                    editingDraft={editingDraft}
                    onStartEdit={() => { setEditingId(m.id); setEditingDraft(m.content); }}
                    onCancelEdit={() => { setEditingId(null); setEditingDraft(''); }}
                    onSubmitEdit={() => {
                      submitEdit(m.id, editingDraft);
                      setEditingId(null);
                      setEditingDraft('');
                    }}
                    onChangeEdit={setEditingDraft}
                    onRegenerate={regenerate}
                    busy={busy}
                  />
                );
              })}
            </AnimatePresence>
          </div>
        </main>

        {/* COMPOSER */}
        <footer className="composer">
          <div className="composer__inner">
            {error && (
              <div className="composer__error">
                <span className="auth__error-tag">ERR</span> {error}
              </div>
            )}
            <div className="composer__field">
              <span className="composer__prompt">›</span>
              <textarea
                ref={taRef}
                className="composer__input"
                placeholder={activeId ? 'Continue the conversation...' : 'Start a new conversation. Shift+Enter for newline.'}
                value={input}
                onChange={(e) => setInput(e.target.value)}
                onKeyDown={onKeyDown}
                rows={1}
                disabled={busy}
              />
              {busy ? (
                <button
                  type="button"
                  className="btn btn--ghost btn--danger composer__send"
                  onClick={stopStream}
                >
                  STOP <span style={{ marginLeft: 6 }}>■</span>
                </button>
              ) : (
                <button
                  type="button"
                  className="btn composer__send"
                  onClick={() => send(input)}
                  disabled={!input.trim()}
                >
                  SEND <span style={{ marginLeft: 6 }}>↵</span>
                </button>
              )}
            </div>
            <div className="composer__hint label-mono">
              ENTER TO SEND  ·  SHIFT+ENTER FOR NEWLINE  ·  HISTORY PERSISTS PER USER
            </div>
          </div>
        </footer>
      </section>
    </motion.div>
  );
}

/* ============================================================
   Helpers + sub-components
   ============================================================ */

function formatRelative(iso) {
  const d = new Date(iso);
  const diffMs = Date.now() - d.getTime();
  const min = Math.floor(diffMs / 60000);
  if (min < 1) return 'now';
  if (min < 60) return `${min}m`;
  const h = Math.floor(min / 60);
  if (h < 24) return `${h}h`;
  const days = Math.floor(h / 24);
  if (days < 7) return `${days}d`;
  return d.toLocaleDateString([], { month: 'short', day: 'numeric' });
}

function EmptyState({ username, onPick }) {
  return (
    <motion.div
      className="empty"
      initial={{ opacity: 0, y: 20 }}
      animate={{ opacity: 1, y: 0 }}
      transition={{ duration: 0.5, delay: 0.1, ease: [0.16, 1, 0.3, 1] }}
    >
      <span className="label-mono label-mono--bright">// READY</span>
      <h2 className="empty__title serif-display">
        Good to see you, <em className="italic-display">{username}</em>.<br />
        What are we thinking about today?
      </h2>
      <p className="empty__sub">
        Pick a starter or write your own. Conversations are saved.
      </p>
      <ul className="empty__starters">
        {PROMPTS.map((p, i) => (
          <motion.li
            key={p}
            initial={{ opacity: 0, x: -8 }}
            animate={{ opacity: 1, x: 0 }}
            transition={{ delay: 0.15 + i * 0.05, duration: 0.4 }}
          >
            <button className="starter" onClick={() => onPick(p)}>
              <span className="starter__num">0{i + 1}</span>
              <span className="starter__text">{p}</span>
              <span className="starter__arrow">↗</span>
            </button>
          </motion.li>
        ))}
      </ul>
    </motion.div>
  );
}

function MessageBlock({
  message,
  isLastAssistant,
  isEditing,
  editingDraft,
  onStartEdit,
  onCancelEdit,
  onSubmitEdit,
  onChangeEdit,
  onRegenerate,
  busy,
}) {
  const { role, content, model, durationMs, clientLatency, ts, streaming, sources } = message;
  const isUser = role === 'user';
  const isSystem = role === 'system';
  const isAssistant = role === 'assistant';

  const time = new Date(ts).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });

  return (
    <motion.article
      className={`msg msg--${role}`}
      initial={{ opacity: 0, y: 10 }}
      animate={{ opacity: 1, y: 0 }}
      transition={{ duration: 0.4, ease: [0.16, 1, 0.3, 1] }}
    >
      <header className="msg__head">
        <div className="msg__role">
          {isUser && <span className="msg__role-tag msg__role-tag--user">YOU</span>}
          {isAssistant && <span className="msg__role-tag msg__role-tag--bot">SIGNAL</span>}
          {isSystem && <span className="msg__role-tag msg__role-tag--err">SYS</span>}
        </div>
        <div className="msg__meta">
          {isAssistant && streaming && <span className="label-mono label-mono--bright">STREAMING</span>}
          {isAssistant && model && <span className="label-mono">{model.toUpperCase()}</span>}
          {isAssistant && durationMs != null && <span className="label-mono">{Math.round(durationMs)}MS</span>}
          {isAssistant && clientLatency != null && <span className="label-mono">RTT {clientLatency}MS</span>}
          <span className="label-mono">{time}</span>
        </div>
      </header>

      <div className={`msg__body ${isUser ? 'msg__body--user' : ''}`}>
        {isEditing && isUser ? (
          <div className="msg__editor">
            <textarea
              className="msg__editor-input"
              value={editingDraft}
              onChange={(e) => onChangeEdit(e.target.value)}
              autoFocus
              onKeyDown={(e) => {
                if (e.key === 'Escape') onCancelEdit();
                if (e.key === 'Enter' && (e.metaKey || e.ctrlKey)) onSubmitEdit();
              }}
              rows={3}
            />
            <div className="msg__editor-actions">
              <button className="btn btn--ghost msg__editor-btn" onClick={onCancelEdit}>
                CANCEL
              </button>
              <button
                className="btn msg__editor-btn"
                onClick={onSubmitEdit}
                disabled={!editingDraft.trim() || busy}
              >
                SAVE & RESEND
              </button>
            </div>
            <span className="msg__editor-hint label-mono">CMD/CTRL+ENTER TO SAVE  ·  ESC TO CANCEL</span>
          </div>
        ) : isUser || isSystem ? (
          <p className="msg__text">{content}</p>
        ) : (
          <div className="prose">
            {content
              ? <ReactMarkdown remarkPlugins={[remarkGfm]}>{content}</ReactMarkdown>
              : <span className="prose__waiting label-mono">connecting<span className="dots"><span>.</span><span>.</span><span>.</span></span></span>
            }
            {streaming && content && <span className="cursor-blink">▍</span>}
          </div>
        )}
      </div>

      {/* Sources from RAG */}
      {isAssistant && sources && sources.length > 0 && (
        <div className="msg__sources">
          <div className="msg__sources-head label-mono">
            // SOURCES ({sources.length})
          </div>
          <ul className="msg__sources-list">
            {sources.map((s, i) => (
              <li key={i} className="msg__source">
                <div className="msg__source-head">
                  <span className="msg__source-num">[{i + 1}]</span>
                  <span className="msg__source-name">{s.filename}</span>
                  <span className="msg__source-meta label-mono">
                    CHUNK {s.chunkIndex} · dist {s.distance}
                  </span>
                </div>
                <p className="msg__source-preview">{s.preview}</p>
              </li>
            ))}
          </ul>
        </div>
      )}

      {/* Action row */}
      {!streaming && !isEditing && (
        <div className="msg__actions">
          {isUser && (
            <button className="msg__action" onClick={onStartEdit} disabled={busy}>
              <span className="msg__action-icon">✎</span> EDIT
            </button>
          )}
          {isAssistant && isLastAssistant && (
            <button className="msg__action" onClick={onRegenerate} disabled={busy}>
              <span className="msg__action-icon">↻</span> REGENERATE
            </button>
          )}
        </div>
      )}
    </motion.article>
  );
}

function PersonaPanel({ open, onToggle, value, onChange }) {
  return (
    <motion.div
      className="persona"
      initial={{ opacity: 0, y: 12 }}
      animate={{ opacity: 1, y: 0 }}
      transition={{ duration: 0.4, delay: 0.05 }}
    >
      <button className="persona__toggle" onClick={onToggle}>
        <span className="label-mono label-mono--bright">// CONFIGURE PERSONA</span>
        <span className="persona__chevron">{open ? '−' : '+'}</span>
      </button>

      {open && (
        <motion.div
          className="persona__body"
          initial={{ opacity: 0, height: 0 }}
          animate={{ opacity: 1, height: 'auto' }}
          transition={{ duration: 0.3, ease: [0.16, 1, 0.3, 1] }}
        >
          <p className="persona__hint">
            Optional. The AI will follow these instructions for the entire conversation.
            Leave blank for default behavior.
          </p>

          <div className="persona__presets">
            {PERSONA_PRESETS.map((p) => (
              <button
                key={p.name}
                className={`persona__preset ${value === p.body ? 'persona__preset--active' : ''}`}
                onClick={() => onChange(p.body)}
              >
                <span className="persona__preset-name">{p.name}</span>
                <span className="persona__preset-arrow">↗</span>
              </button>
            ))}
          </div>

          <textarea
            className="persona__textarea"
            placeholder="Or write your own. e.g. 'You are a marketing copywriter who writes punchy 5-word headlines.'"
            value={value}
            onChange={(e) => onChange(e.target.value)}
            rows={4}
          />

          {value && (
            <button className="persona__clear" onClick={() => onChange('')}>
              Clear
            </button>
          )}
        </motion.div>
      )}
    </motion.div>
  );
}

function RagToggle({ value, onChange }) {
  return (
    <motion.div
      className="rag-toggle"
      initial={{ opacity: 0, y: 12 }}
      animate={{ opacity: 1, y: 0 }}
      transition={{ duration: 0.4 }}
    >
      <button
        className={`rag-toggle__btn ${value ? 'rag-toggle__btn--on' : ''}`}
        onClick={() => onChange(!value)}
        type="button"
      >
        <span className="rag-toggle__indicator">
          <span className="rag-toggle__dot" />
        </span>
        <span className="rag-toggle__text">
          <span className="label-mono label-mono--bright">
            // USE MY DOCUMENTS
          </span>
          <span className="rag-toggle__hint">
            {value
              ? 'Answers will be grounded in your uploaded files.'
              : 'Off — answers from general knowledge only.'}
          </span>
        </span>
        <span className="rag-toggle__state label-mono">
          {value ? 'ON' : 'OFF'}
        </span>
      </button>
    </motion.div>
  );
}