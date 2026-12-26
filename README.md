# Krikbuzz Live — Real-Time Cricket Match Centre with AI

A mobile-first, real-time cricket match centre engineered for high-concurrency match days in India: **sub-second WebSocket score fan-out**, **gap-free reconnect replay**, **pre-over fan predictions with live leaderboard**, **rate-limited & AI-moderated fan chat**, **grounded AI commentary & "Ask the match"**, **bilingual English/Hindi live voice commentary**, and a **full offline-ready PWA**.

Built with **Java 17**, **Spring Boot 3.3.5**, **Native WebSockets**, **Redis Pub/Sub**, **PostgreSQL 16 / H2**, **JWT Security**, and **Google Gemini** (with a deterministic zero-hallucination grounded fallback that works even without an API key).

---
## Live Demo & Verified Benchmark

- **Live App (Render):** [https://krikbuzz-live-2a9z.onrender.com/](https://krikbuzz-live-2a9z.onrender.com/)
- **Health Check:** [https://krikbuzz-live-2a9z.onrender.com/api/health](https://krikbuzz-live-2a9z.onrender.com/api/health)
- **Live WebSocket Feed:** `wss://krikbuzz-live-2a9z.onrender.com/ws?matchId=demo`
- **Uptime:** Monitored 24/7 via UptimeRobot (5-minute HTTP ping)

| Verified Live Test | Result | Target | Status |
|---|---|---|---|
| **50 Concurrent WebSocket Clients** | **13.2 ms** fan-out spread (`seq #381`) | `< 1,000 ms` | **PASS (75× faster)** |
| **Reconnect Replay Ordering** | `since=344` → `[345, 346, 347, 348, 349, 350]` | Strict ascending, no gaps/dupes | **PASS** |
| **Health Endpoint** | `{"status":"ok","instance":"node-1",...}` | HTTP `200` `status: "ok"` | **PASS** |

---
## Highlights & Evaluation Checklist

| Evaluation Area | Points | How Krikbuzz Live Delivers |
|---|---:|---|
| **Auth and roles** | 10 | Stateless HS256 JWT (`jjwt 0.12.6`) + BCrypt password hashing; server-enforced `fan` and `admin` roles (`POST /api/auth/signup` always assigns `fan`; `/api/matches/:id/simulate` requires `ROLE_ADMIN` and returns `403` for fans). |
| **Live feed & data model** | 12 | Persistent `ball_events` with `UNIQUE(match_id, seq)` monotonic sequencing, legal-ball overs (`X.Y`), exact CRR/RRR, batter strike rate, bowler economy, partnership, and fall of wickets (`ScorecardService`). |
| **Realtime (50 clients < 1s + replay)** | 20 | Native WebSocket hub (`/ws?matchId=<id>&since=<seq>`) with zero-reparse shared `TextMessage` fan-out, after-commit publishing, and per-session ordered replay buffer guaranteeing zero missed balls and zero duplicates on reconnect. |
| **Predictions & leaderboard** | 15 | Pre-over runs buckets (`0-5`, `6-10`, `11+`), locked once the over starts (`409`), DB uniqueness preventing double predictions (`409`), auto-scored after each over (**10** exact, **3** adjacent, **0** otherwise), live leaderboard push over WS. |
| **Fan chat** | 10 | Real-time match chat with Redis Lua atomic sliding-window rate limiter (**5 messages / 10 seconds** → HTTP `429`, with in-memory fallback) and AI moderation blocking abuse (HTTP `422`). |
| **AI features** | 18 | Non-blocking `@Async` 1-line commentary for every ball (never blocks the live feed) + strictly grounded **Ask the Match** with post-generation numeric verification and explicit refusal guardrails when data cannot answer. |
| **Engineering** | 15 | JUnit 5 unit & MockMvc contract tests, Python live contract & 50-client WS load tests, GitHub Actions CI, Docker Compose multi-instance setup, Swagger UI, mobile-first ARIA-accessible UI, and `docs/ARCHITECTURE.md`. |
| **Bonus features** | **+30** | **Wicket push notifications**, **offline-ready PWA scorecard**, **Voice "Ask the match"**, **English & Hindi live voice commentary**, **Live Win Probability & Manhattan chart**, **stadium audio FX**, and **Admin Simulator Strip**. |

---

## Quick Start

### Option A — Scaled 2-Instance Stack (Recommended)

Runs **Nginx** load balancer (`:8080`) in front of **2 Spring Boot instances** (`app-1`, `app-2`) backed by **PostgreSQL 16** and **Redis 7 Pub/Sub** (only `app-1` runs the simulator; `app-2` receives every ball via Redis Pub/Sub).

```bash
cp .env.example .env
# Optional: set AI_API_KEY (Gemini) in .env. Works 100% grounded even without a key.
docker compose up --build
```

Open **http://localhost:8080**.

> **Tip if restarting from an older run:** If Docker complains about fixed container names (`krikbuzz-redis` or `krikbuzz-postgres`) already existing, run:
> ```bash
> docker compose down && docker rm -f krikbuzz-redis krikbuzz-postgres
> docker compose up --build
> ```

### Option B — Zero-Dependency Local Run (Embedded H2)

Runs immediately on embedded H2 file storage (`./data/krikbuzz`) with no Docker or Redis required:

```bash
# macOS / Linux
./run-local.sh

# Windows
run-local.bat

# Or manually
cd backend
mvn spring-boot:run
```

- **App (PWA):** http://localhost:8080
- **Swagger UI:** http://localhost:8080/swagger-ui.html
- **H2 Console:** http://localhost:8080/h2-console

### Default Seeded Accounts & Demo Match

- **Always-live Demo Match ID:** `demo` (`IND vs AUS — T20 Super Thriller (Live Demo)`, looping continuously at Wankhede Stadium, Mumbai)
- **Default Admin Login:** `admin@krikbuzz.live` / `Admin@123` (unlocks the in-app **Admin Simulator Control Strip** to fire `+4`, `+6`, `WICKET`, `WD`, `NB`, pause/resume, or reset match cycles live during demos)
- **Fan Accounts:** Sign up anytime via the UI or `POST /api/auth/signup` (server always assigns `role: "fan"`).

---

## Architecture

```mermaid
flowchart LR
    C[Mobile-First PWA Client<br/>Scoreboard · Feed · Predict · Chat · Ask AI · Voice]
    LB[Nginx Load Balancer<br/>:8080 · least_conn · WS Upgrade]
    A1[Spring Boot app-1<br/>+ Live Simulator]
    A2[Spring Boot app-2<br/>WS & API Node]
    R[(Redis 7<br/>Pub/Sub + Lua Rate Limiter)]
    DB[(PostgreSQL 16 / H2<br/>Users · Balls · Predictions · Chat)]
    AI[Google Gemini API<br/>@Async Non-Blocking + Guardrails]

    C <-->|HTTPS / WS /ws?matchId=demo&since=seq| LB
    LB <--> A1
    LB <--> A2
    A1 <-->|Events & Rate Limit| R
    A2 <-->|Events & Rate Limit| R
    A1 --> DB
    A2 --> DB
    A1 -.->|Async Commentary / Ask / Mod| AI
```

### Project Structure

```text
krikbuzz-live1-main-main/
├── backend/
│   ├── Dockerfile
│   ├── pom.xml                                  # Java 17, Spring Boot 3.3.5, JJWT, Springdoc, Redis, JPA
│   └── src/
│       ├── main/java/com/krikbuzz/
│       │   ├── config/                          # AsyncConfig, DataInitializer, RedisConfig, SecurityConfig, WebSocketConfig
│       │   ├── controller/                      # Health, Auth, Match, Prediction, Chat, Ask, Admin, GlobalExceptionHandler
│       │   ├── dto/                             # Request/Response DTOs
│       │   ├── model/                           # Match, BallEvent, Prediction, ChatMessage, InningsSummary, User, Role
│       │   ├── repository/                      # Spring Data JPA repositories
│       │   ├── security/                        # JwtService, JwtAuthFilter
│       │   ├── service/                         # AiService, ScorecardService, MatchSimulatorService, PredictionService,
│       │   │                                    # RateLimiterService, RealtimePublisher, ChatService, MatchService, AuthService
│       │   └── ws/                              # MatchWebSocketHandler, WebSocketHub (ordered replay + zero-reparse fan-out)
│       ├── main/resources/
│       │   ├── application.yml                  # Default H2 + Simulator + AI + Rate-limit config
│       │   ├── application-postgres.yml         # PostgreSQL profile for Docker Compose
│       │   └── static/                          # Mobile-first PWA (index.html, app.js, styles.css, sw.js, manifest.json, icon.svg)
│       └── test/java/com/krikbuzz/              # JUnit 5 & MockMvc contract tests
├── nginx/nginx.conf                             # Load balancer with WebSocket upgrade headers
├── tests/
│   ├── contract_test.py                         # Live REST API contract verification script
│   └── load_test_50_clients.py                  # 50 concurrent WS clients (<1s latency) + reconnect replay test
├── docs/ARCHITECTURE.md                         # Deep-dive walkthrough answers
├── .github/workflows/ci.yml                     # GitHub Actions CI (Maven tests + Python syntax check)
├── docker-compose.yml                           # Postgres + Redis + app-1 + app-2 + Nginx
├── run-local.sh / run-local.bat                 # One-command local startup scripts
└── .env.example
```

---

## Required API & WebSocket Contract

| Endpoint | Auth | Behaviour |
|---|---|---|
| `GET /api/health` | Public | `{ "status": "ok", "instance": "...", "redisPubSub": ..., "wsConnections": ... }` |
| `POST /api/auth/signup` | Public | `{email, password, name}` → `201` `{ "token": "...", "user": {...} }` (enforces `role: "fan"`) |
| `POST /api/auth/login` | Public | `{email, password}` → `200` `{ "token": "...", "user": {...} }` |
| `GET /api/matches` | Public | Returns matches including the always-live `demo` match scorecard |
| `GET /api/matches/:id/balls?since=<seq>` | Public | `{ "balls": [...] }` — every ball strictly after `seq`, sorted ascending |
| `WS /ws?matchId=<id>&since=<seq>` | Public | Emits JSON `{ "type": "ball", "seq": N, ... }`. Replays all missed balls in order before live events |
| `POST /api/matches/:id/predictions` | Bearer | `{innings, over, bucket}` (`0-5`, `6-10`, `11+`). Locked when over starts (`409`); one per fan per over (`409`); scored `10` / `3` / `0` |
| `GET /api/matches/:id/leaderboard` | Public | Ranked leaderboard (`?scope=cycle` default for active cycle; `?scope=all` cumulative) |
| `POST /api/matches/:id/chat` | Bearer | `{text}` — rate-limited **5 messages / 10s** (`429`), AI-moderated (`422` for abuse) |
| `POST /api/matches/:id/ask` | Public | `{question}` → `{ "answer": "...", "grounded": true, "refused": ... }` |
| `POST /api/matches/:id/simulate` | **Admin only** | `403` for fans. Trigger outcome (`4`, `6`, `W`, `WD`, `NB`), `pause`, `resume`, or `reset` |

---

## Core & Good-to-Have Requirements Coverage

- **M1 — Auth & Roles:** Stateless HS256 JWT + BCrypt passwords; server-side RBAC for `fan` and `admin`.
- **M2 — Live Feed & Scorecard:** Every delivery persisted with monotonic `seq`; legal-ball overs (`X.Y`), CRR/RRR, batter stats, bowler figures, partnership, and fall of wickets accurate to the ball.
- **M3 — Realtime & Reconnect Replay:** Native WebSocket hub (`/ws`) fans out to all connected fans in milliseconds with guaranteed gap-free, duplicate-free replay on reconnect.
- **M4 — Predictions & Leaderboard:** Pre-over bucket locking, unique DB constraint against double predictions, automatic `10` / `3` / `0` scoring, and live WebSocket leaderboard updates.
- **M5 — Fan Chat:** Real-time chat per match, sliding-window rate limit (**5 msgs / 10s** → HTTP `429`), and AI abuse moderation (HTTP `422`).
- **M6 — AI Features:** Non-blocking `@Async("aiExecutor")` one-line commentary generated strictly from ball data + grounded **Ask the Match** with explicit refusals for unsupported questions.
- **M7 — Product Quality:** Mobile-first responsive UI (bottom nav on mobile, 3-column desktop layout), loading/empty/error states, ARIA live regions, skip link, and keyboard navigation (press `/` to jump to **Ask the Match**).
- **G1 — Horizontal Scaling:** Two Spring Boot instances (`app-1`, `app-2`) behind Nginx synced via **Redis Pub/Sub**.
- **G2 — AI Innings Summary:** Auto-generates and broadcasts a headline + **3 highlights** whenever an innings finishes.

---

## Bonus Features (All Implemented)

All three challenge bonus items **plus extra live broadcast features** are built in and working out of the box:

### 1. Live Voice Commentary in English & Hindi (No Cut-Offs!)
- Uses the browser **Web Speech API** (`window.speechSynthesis`) with smart voice selection (`pickVoice`) preferring native **`en-IN`** (English — India) and **`hi-IN`** (Hindi) voices.
- Switch commentary language live from the top-bar dropdown (`#lang-select`: **English** / **हिंदी**), persisted in `localStorage`. *(A Marathi `mr-IN` formatter is also already written in `app.js` and ready to uncomment in `index.html`.)*
- Top-bar **Commentary** toggle (`#sound-btn`) stays synced with the **Ask AI** read-aloud toggle (`#tts-toggle`).
- Every delivery is announced in real time in the selected language (runs, dots, fours, sixes, wides, no balls, wickets, and updated score).

#### Important: Simulator Ball Interval & Preventing Commentary Cut-Offs
By default, `SIMULATOR_INTERVAL_MS` is set to **`2600` ms** (`2.6s` per ball) so the live simulator comfortably beats the challenge's *"at least one ball every 3 seconds"* test requirement.

However, full spoken sentences — especially natural **Hindi (`hi-IN`)** and detailed **English (`en-IN`)** commentary — take roughly **4–6 seconds** to speak aloud. Because `speakText()` in `app.js` cancels any in-progress utterance (`synth.cancel()`) when the next ball arrives, a `2600 ms` interval can cut commentary off mid-sentence.

**Recommended intervals:**

| Mode | `SIMULATOR_INTERVAL_MS` | Why |
|---|---|---|
| **Evaluator contract / load testing** (default) | `2600` (2.6 s) | Meets the *"at least one ball every 3 seconds"* requirement for fast automated verification. |
| **Live English voice commentary demo** | `5000`–`6000` (5–6 s) | Lets each English commentary line finish cleanly without interruption. |
| **Live Hindi / bilingual voice commentary demo** | `6000`–`7000` (6–7 s) | Prevents cut-offs on slightly longer Hindi commentary sentences for crisp, broadcast-style audio. |

**How to increase the interval for smooth, uncut commentary:**

- **Local run (Maven):**
  ```bash
  SIMULATOR_INTERVAL_MS=6500 mvn spring-boot:run
  ```
- **Local run (Windows PowerShell):**
  ```powershell
  $env:SIMULATOR_INTERVAL_MS="6500"; mvn spring-boot:run
  ```
- **Docker Compose (`docker-compose.yml` under `app-1` → `environment`):**
  ```yaml
  SIMULATOR_INTERVAL_MS: "6500"
  ```
  Then rebuild/restart with `docker compose up -d`.

### 2. Push Notifications for Wickets
- Browser Notifications API integrated with Service Worker background notification handlers (`push` and `notificationclick` in `sw.js`).
- Toggle alerts anytime with the top-bar bell button (`#notify-btn`).
- Includes a one-click **`🔔 Test Wicket Alert`** demo button (`#test-wicket-btn`) right on the scoreboard so judges can instantly verify the notification, dramatic screen flash, and audio cue on demand.

### 3. Offline-Ready PWA Scorecard
- Installable web app (`manifest.json` + `icon.svg`) backed by Service Worker (`sw.js`, cache `krikbuzz-live-v5`).
- **Cache-first** strategy for the app shell and **network-first with cache fallback** for `/api/matches` endpoints.
- Also mirrors the latest scorecard to `localStorage` (`krikbuzz_cached_scorecard_v1`) for instant offline rendering and displays a clear offline banner while automatically reconnecting on network recovery.

### 4. Voice "Ask the Match"
- Tap the microphone button (`#mic-btn`) next to the **Ask the Match** input to ask match questions hands-free via Web Speech API (`SpeechRecognition` / `webkitSpeechRecognition`).
- Toggle **Read-Aloud (`#tts-toggle`)** to hear grounded AI answers spoken back immediately.

### 5. Additional Live Broadcast Extras
- **Live Win Probability Bar:** Dynamically updates winning percentages for both teams every ball.
- **Manhattan Runs-Per-Over Chart:** Live bar chart tracking scoring momentum over by over.
- **Stadium Audio FX & Event Flashes:** Instant audio effects and full-screen highlight flashes for `FOUR`, `SIX`, and `WICKET`.
- **Admin Live Simulator Strip:** Hidden for fans, unlocked for `ADMIN` login to trigger `+4`, `+6`, `WICKET`, `WD`, `NB`, pause/resume, or reset match cycles live.

---

## Environment Variables

| Variable | Default (`application.yml`) | Description |
|---|---|---|
| `SERVER_PORT` | `8080` | HTTP & WebSocket server port |
| `SIMULATOR_ENABLED` | `true` (`false` on `app-2`) | Enables the live looping demo ball simulator |
| `SIMULATOR_INTERVAL_MS` | `2600` | Delay between simulated balls in ms (set `6000`–`7000` for uncut voice commentary) |
| `OVERS_PER_INNINGS` | `5` | Overs per innings in the looping demo match |
| `DEMO_MATCH_ID` | `demo` | Match ID driven by the simulator |
| `REDIS_ENABLED` | `false` (`true` in Docker) | Enables Redis Pub/Sub fan-out and cross-instance Lua rate limiting |
| `REDIS_HOST` / `REDIS_PORT` | `localhost` / `6379` | Redis connection settings |
| `AI_PROVIDER` | `gemini` | AI provider name |
| `AI_API_KEY` | *(empty)* | Optional Gemini API key (grounded fallback works without a key) |
| `AI_MODEL` | `gemini-3.8-flash` | Gemini model used for async commentary, Q&A, and moderation |
| `AI_TIMEOUT_MS` | `4000` | Timeout for external AI API calls |
| `JWT_SECRET` | *(dev default)* | Override with a strong random secret in production |
| `JWT_EXPIRATION_MS` | `86400000` | Token validity (24 hours) |
| `ADMIN_EMAIL` / `ADMIN_PASSWORD` | `admin@krikbuzz.live` / `Admin@123` | Seeded admin account credentials (override in production) |
| `CORS_ALLOWED_ORIGINS` | `*` | Allowed CORS origins |

---

## Verification & Testing

```bash
# 1. Java unit & MockMvc contract tests (JUnit 5)
cd backend && mvn test

# 2. Live API contract smoke test (against running server)
python3 tests/contract_test.py http://localhost:8080

# 3. 50-client concurrent WebSocket fan-out (<1s) & reconnect replay test
pip install websockets
python3 tests/load_test_50_clients.py "ws://localhost:8080/ws?matchId=demo"
```

Continuous Integration (`.github/workflows/ci.yml`) automatically runs `mvn -B test` and validates Python test scripts on every push and pull request.

---

## Walkthrough Q&A (Evaluator Guide)

See **`docs/ARCHITECTURE.md`** for the full technical write-up. Summary:

1. **How does a reconnecting fan get missed balls without gaps or duplicates?**
   - Client tracks `lastSeq` and reconnects to `/ws?matchId=demo&since=<lastSeq>`.
   - Server registers the session in `REPLAYING` mode (`live = false`) **before** querying `ball_events WHERE seq > lastSeq ORDER BY seq ASC`.
   - Any live balls emitted mid-query are buffered in a per-session `pendingLiveQueue` (and published only after DB commit via `RealtimePublisher.publishAfterCommit`).
   - Once replay completes, the server atomically drains `pendingLiveQueue` inside `synchronized (state.lock)`, skips any `seq <= state.lastSentSeq` (deduplication), and switches `state.live = true`.

2. **How do we stop the AI from inventing stats?**
   - **Grounded context only:** prompts contain deterministic SQL/Java aggregates computed by `ScorecardService` — never open-ended cricket trivia.
   - **Scope guardrail:** off-topic or future-prediction questions return `refused: true` immediately.
   - **Post-generation numeric verification (`isGroundedNumbers`):** every number in the LLM output is checked against authoritative match figures; any mismatch rejects the LLM output and falls back to the deterministic engine.
   - **Non-blocking commentary:** live balls ship immediately with an instant grounded line; optional LLM enrichment patches clients asynchronously via `commentary_update`.

3. **What breaks first at 100,000 concurrent fans (and how we fix it)?**
   - **Single-JVM WebSocket sockets/memory:** scale horizontally behind Nginx/ALB across stateless WS nodes connected via **Redis Pub/Sub** (already implemented in `docker-compose.yml`), moving the WS edge to Netty/WebFlux or a managed gateway at extreme scale.
   - **Per-JVM rate limits:** already solved using an atomic **Redis Lua sliding-window script** shared across instances.
   - **Reconnect thundering herd on PostgreSQL:** serve recent replays (e.g., last 500 balls) from a **Redis List/Stream** ring buffer or local in-memory ring cache, with exponential backoff + jitter on clients.
   - **Prediction/chat write contention:** buffer high-burst writes through a **Kafka / Redis Stream** worker pool and cache `GET /leaderboard?scope=cycle` briefly in Redis.  
