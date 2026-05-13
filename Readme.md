# SIGNAL — AI Chatbot

A full-stack, self-hosted AI chatbot with secure auth, persistent conversations, token-by-token streaming, custom personas, and **Retrieval-Augmented Generation (RAG)** over uploaded documents. Built from scratch with Spring Boot 4, React, Postgres, pgvector, and a local Llama 3.2 instance via Ollama.

> No external LLM APIs. No data leaves your machine. Everything runs locally.

---

## Demo

After login, users can:

- Chat with a local Llama 3.2 model
- Watch responses stream in token-by-token (no 30-second waits)
- Stop generation mid-stream, edit previous messages, or regenerate replies
- Configure a **persona** for the conversation (e.g. "Shakespearean tutor", "JSON-only API")
- Upload PDFs / text files into a personal knowledge base
- Toggle "Use my documents" per conversation — answers are then grounded in the user's own files, with source citations

---

## Architecture

```
┌──────────────────────┐         ┌─────────────────────────┐         ┌────────────────────┐
│   React + Vite UI    │ ◄────► │  Spring Boot 4 backend  │ ◄────► │  Ollama (local)    │
│   (port 5173)        │   SSE   │  (port 8080)           │   HTTP  │  llama3.2          │
│                      │   JWT   │                        │         │  nomic-embed-text  │
└──────────────────────┘         └────────────┬────────────┘         └────────────────────┘
                                              │
                                              │ JDBC
                                              ▼
                                  ┌─────────────────────────┐
                                  │ Postgres 16 + pgvector  │
                                  │ (port 5432, Docker)     │
                                  │                         │
                                  │  users                  │
                                  │  refresh_tokens         │
                                  │  conversations          │
                                  │  chat_messages          │
                                  │  documents              │
                                  │  document_chunks        │
                                  │   (VECTOR(768), HNSW)   │
                                  └─────────────────────────┘
```

### Tech stack

**Backend**
- Spring Boot 4.0 (Java 21)
- Spring Security with JWT + refresh-token rotation (BCrypt password hashing)
- Spring Data JPA (entities) + JdbcTemplate (vector queries)
- Server-Sent Events (SSE) for streaming
- Apache PDFBox for PDF text extraction
- jjwt for JWT signing/verification
- springdoc-openapi for Swagger UI

**Database**
- Postgres 16
- [pgvector](https://github.com/pgvector/pgvector) extension for vector similarity search
- HNSW index on a `vector(768)` column

**Frontend**
- React 18 + Vite
- React Router
- framer-motion for animations
- react-markdown + remark-gfm for rendering chat replies

**AI**
- [Ollama](https://ollama.com) running locally
- `llama3.2` for chat completion
- `nomic-embed-text` for 768-dim embeddings

---

## Features

| Feature | Description |
|---|---|
| 🔐 **Auth** | Register / login / logout with JWT access tokens (15 min) + DB-backed refresh tokens (7 days, rotated on use) |
| 💬 **Conversations** | Persisted per-user. Click any past conversation in the sidebar to resume. |
| 📡 **Streaming** | Real token-by-token output via SSE. Click STOP to interrupt; partial reply is saved. |
| ✎ **Edit & Regenerate** | Edit any prior user message (truncates and re-streams). Regenerate the last reply. |
| 🎭 **Personas** | Per-conversation system prompts. Presets included (Java Tutor, JSON Only, Roast Mode, Shakespeare). |
| 📚 **RAG** | Upload PDF / TXT / MD files. They're chunked, embedded with `nomic-embed-text`, stored in pgvector. Per-conversation toggle injects the top-K relevant chunks into the prompt. |
| 📎 **Source citations** | When RAG is on, the UI shows which file chunks were used for each answer (filename, chunk index, cosine distance, text preview). |
| 🛡️ **User isolation** | Every conversation, document, and chunk is scoped to its owner. Postgres FKs enforce this. |

---

## Prerequisites

- **Java 21** (`java -version`)
- **Maven 3.9+** (`mvn -version`)
- **Node.js 18+** (`node -v`)
- **Docker Desktop** (for Postgres + pgvector)
- **Ollama** running locally — [install](https://ollama.com)

---

## Getting started

### 1. Pull the AI models

```bash
ollama pull llama3.2
ollama pull nomic-embed-text
```

Verify Ollama is running on the default port:

```bash
curl http://localhost:11434/api/tags
```

### 2. Start Postgres (with pgvector)

A `docker-compose.yml` is included in the repo. From the project root:

```bash
docker compose up -d
```

Verify it's up:

```bash
docker ps
# Should show chatbot-postgres
```

The first run downloads the `pgvector/pgvector:pg16` image (~150 MB). Subsequent starts take 2 seconds.

### 3. Run the database setup script

Connect to the DB:

```bash
docker exec -it chatbot-postgres psql -U chatbot -d chatbot
```

Then run the contents of `db/schema.sql` (the `documents` and `document_chunks` tables and pgvector extension). The other tables (`users`, `conversations`, etc.) are created automatically by Hibernate on first app start.

```sql
\i /path/to/db/schema.sql
```

Or copy-paste the script contents directly into psql.

### 4. Start the backend

```bash
cd backend
mvn clean spring-boot:run
```

The app starts on `http://localhost:8080`. Swagger UI: `http://localhost:8080/swagger-ui.html`.

### 5. Start the frontend

```bash
cd frontend
npm install
npm run dev
```

Open `http://localhost:5173`. Register an account, then start chatting.

---

## Configuration

All backend config is in `backend/src/main/resources/application.yml`.

```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/chatbot
    username: chatbot
    password: chatbot

ollama:
  base-url: http://localhost:11434
  model: llama3.2
  embedding-model: nomic-embed-text
  embedding-dimensions: 768

jwt:
  secret: ${JWT_SECRET:change-me-this-is-only-for-dev-make-it-at-least-32-chars}
  access-token-expiration-ms: 900000       # 15 minutes
  refresh-token-expiration-ms: 604800000   # 7 days

rag:
  chunk-size: 800           # target chars per chunk
  chunk-overlap: 100        # sliding-window overlap
  max-chunks-per-document: 500
  top-k: 5                  # how many chunks to retrieve per query
  max-distance: 1.2         # ignore chunks with cosine distance > 1.2
```

For production, set `JWT_SECRET` as an environment variable and switch `spring.jpa.hibernate.ddl-auto` to `validate`.

---

## API overview

Full Swagger UI at `http://localhost:8080/swagger-ui.html`.

### Auth
- `POST /api/auth/register` — create an account, returns tokens
- `POST /api/auth/login` — get a fresh token pair
- `POST /api/auth/refresh` — rotate tokens (old refresh token is revoked)
- `POST /api/auth/logout` — revoke a refresh token

### Chat
- `POST /api/chat/stream` — main endpoint. SSE. Accepts:
    - `{ message, conversationId?, systemPrompt?, useRag? }` — normal send
    - `{ conversationId, regenerate: true }` — re-stream the last assistant reply
    - `{ conversationId, editMessageId, message }` — edit a user msg + re-stream
- `GET /api/chat/conversations` — list my conversations
- `GET /api/chat/conversations/{id}` — full conversation with messages
- `DELETE /api/chat/conversations/{id}`

### Documents (RAG)
- `POST /api/documents/upload` — multipart upload (PDF/TXT/MD). Returns chunk count.
- `GET /api/documents` — list my documents
- `DELETE /api/documents/{id}` — delete and cascade chunks

All endpoints under `/api/chat` and `/api/documents` require a valid `Authorization: Bearer <accessToken>` header.

---

## How RAG works here

1. **Ingestion** (once per upload):
    - Extract plain text from PDF/TXT/MD
    - Split into ~800-char chunks at paragraph/sentence boundaries with 100-char overlap
    - For each chunk: call `nomic-embed-text` → get a 768-dim vector
    - Insert into `document_chunks` with the vector as `VECTOR(768)`

2. **Retrieval** (every user message, if `useRag` is on):
    - Embed the user's question with the same model
    - SQL: `SELECT content FROM document_chunks WHERE user_id = :u ORDER BY embedding <=> :query LIMIT 5`
    - The HNSW index makes this O(log n) instead of O(n)
    - Filter out chunks with cosine distance > 1.2 (too unrelated)

3. **Generation**:
    - Prepend retrieved chunks to the system message: `"Use this context: [filename: …] …"`
    - Stream the LLM's response via SSE
    - Send a separate `sources` SSE event so the UI can render citations

---

## Project structure

```
.
├── docker-compose.yml          # Postgres + pgvector
├── db/
│   └── schema.sql              # documents + document_chunks tables
│
├── backend/
│   ├── pom.xml
│   └── src/main/
│       ├── java/com/chatbot/AI/ChatBot/
│       │   ├── Controller/     # AuthController, ChatController, DocumentController
│       │   ├── service/        # OllamaService, EmbeddingService, RetrievalService,
│       │   │                   # ConversationService, DocumentIngestionService,
│       │   │                   # AuthService, PdfTextExtractor, TextChunker
│       │   ├── repository/     # JpaRepositories + DocumentChunkDao (vector queries)
│       │   ├── models/         # User, Conversation, ChatMessage, Document, RefreshToken
│       │   ├── dto/            # Request/response DTOs
│       │   ├── security/       # JwtService, JwtAuthenticationFilter, AppUserDetailsService
│       │   ├── config/         # SecurityConfig
│       │   └── util/           # VectorFormat
│       └── resources/
│           └── application.yml
│
└── frontend/
    ├── package.json
    ├── vite.config.js          # proxies /api → localhost:8080
    └── src/
        ├── App.jsx             # router + auth guards
        ├── index.css           # design system (CSS variables)
        ├── lib/api.js          # all backend calls + JWT auto-refresh
        ├── components/
        │   ├── AuthShell.jsx   # shared login/register layout
        │   └── DocumentsPanel.jsx
        └── pages/
            ├── LoginPage.jsx
            ├── RegisterPage.jsx
            └── ChatPage.jsx    # main app
```

---

## Design notes

The UI deliberately avoids the "rounded chat bubbles on a white background" look most chatbots default to. The aesthetic is **terminal-meets-editorial**:

- JetBrains Mono for technical UI, Fraunces serif for AI replies, Instrument Serif italic for accents
- Electric lime (`#d4ff00`) used sparingly as the only accent — most of the palette is near-black
- Sharp 0px-radius corners, asymmetric layouts, 4px grid
- Subtle film grain + gridded background
- All animations use `cubic-bezier(0.16, 1, 0.3, 1)` for that snappy-but-graceful feel

---

## Known limitations

These are intentional tradeoffs for a learning-project scope. Each is a future feature, not a bug:

- **History grows unbounded** — long conversations eventually hit the LLM's context window. No summarization yet.
- **Synchronous ingestion** — uploading a large PDF blocks the HTTP request. Would push to a queue in prod.
- **No rate limiting** on `/api/auth/login` — vulnerable to brute force.
- **No email verification / password reset** — register-and-go for now.
- **Refresh tokens never cleaned up** — revoked tokens stay in the DB forever. A scheduled job could prune them.
- **No re-ranking** — we trust pgvector's similarity ranking directly. Production RAG often adds a cross-encoder rerank pass.
- **JWT can't be revoked mid-lifetime** — logout works by revoking the refresh token, but the access token stays valid for up to 15 more minutes. Acceptable for most cases.

---

## What I learned building this

- How SSE actually works at the HTTP level — and why the browser's `EventSource` can't do POST
- The persistence-layer gotcha when mixing JPA and JdbcTemplate in one transaction (`saveAndFlush`)
- Why JWT is good for stateless API auth, where it falls short, and why refresh tokens exist
- That a 768-dim embedding is just a list of numbers and `cosine_distance < x` is the entire RAG search algorithm
- Why retrieval needs **both** the text and the vector stored side-by-side
- How a well-designed system prompt is doing surprisingly heavy lifting in agentic LLM apps

---

## License

MIT.

---

## Acknowledgments

Built locally with [Ollama](https://ollama.com), [pgvector](https://github.com/pgvector/pgvector), and Spring Boot. Inspired by the architecture of ChatGPT, Claude, Perplexity, and Notion AI — all of which run essentially this same flow at much larger scale.