# SIGNAL — AI Chatbot UI

A React frontend for the Spring Boot chatbot API.

## Prerequisites

- Node.js 18+ (`node -v` to check)
- The Spring Boot backend running on `http://localhost:8080`

## Setup

```bash
npm install
npm run dev
```

Open `http://localhost:5173`.

## How it talks to the backend

Vite is configured to proxy `/api/*` to `http://localhost:8080`.
This means the React app calls `/api/auth/login` and Vite forwards
that to your Spring Boot server. No CORS setup needed.

If your backend runs on a different port, edit `vite.config.js`.

## Auth flow

1. **Register or Login** — receives an `accessToken` and `refreshToken`,
   stored in `localStorage`.
2. **Every API call** — sends the access token in the `Authorization`
   header.
3. **On 401** — the API client automatically uses the refresh token
   to get a new access token and replays the original request. Single
   in-flight refresh is enforced so concurrent 401s don't race.
4. **If refresh fails** — tokens are cleared and the user is sent to
   `/login`.

## Pages

- `/login` — sign in
- `/register` — create an account
- `/chat` — main chat interface (auth required)

## Design notes

The aesthetic is intentional: monospace + serif typography, electric
lime as the only accent, sharp 0px-radius corners, asymmetric layouts.
Built to feel like a developer tool, not a consumer chatbot.

Fonts: JetBrains Mono · Fraunces · Instrument Serif (Google Fonts)
