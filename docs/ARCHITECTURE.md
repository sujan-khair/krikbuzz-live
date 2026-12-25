# Krikbuzz Live — Architecture & Walkthrough Guide

This document directly answers the three core walkthrough questions asked during evaluation.

## 1. How a Reconnecting Fan Gets Every Missed Ball (Zero Gaps, Zero Duplicates)

Every delivery persisted in `ball_events` has a monotonically increasing integer `seq` unique per match (`UNIQUE(match_id, seq)`). The client tracks `lastSeq` in memory and always reconnects to:

```
GET /ws?matchId=demo&since=<lastSeq>
```

On the server (`WebSocketHub` + `MatchWebSocketHandler`), we avoid the classic replay/live race condition with a **per-session ordered replay buffer** and **typed zero-reparse envelopes**:

1. **Register in `REPLAYING` mode immediately**: before querying the database, the new session is added to `matchSessions` with `live = false` and an empty `ConcurrentLinkedQueue<QueuedEvent> pendingLiveQueue`.
2. **After-commit publishing**: `RealtimePublisher.publishAfterCommit(...)` defers WebSocket & Redis broadcasts until the active Spring `@Transactional` commits, ensuring any client reacting to a live ball or leaderboard push reads committed DB rows.
3. **Buffer concurrent live deliveries**: if the simulator emits ball `#48` while the DB query for `seq > 45` is in flight, `deliverToSession()` sees `live == false` and appends `#48` (with its typed `seq`) to `pendingLiveQueue` instead of sending it out of order.
4. **Replay from persistent storage**: server fetches `SELECT * FROM ball_events WHERE match_id = ? AND seq > 45 ORDER BY seq ASC`, sends the `snapshot` event with the authoritative scorecard, and streams `#46`, `#47`, `#48` in order using pre-built `ReplayItem(seq, payload)` (no JSON re-parsing).
5. **Atomic drain & cutover**: inside `synchronized (state.lock)`, the server drains `pendingLiveQueue`, **skipping any message with `seq <= state.lastSentSeq`** (deduplication!), sends newer balls in ascending order, and flips `state.live = true`.
6. **Zero-reparse fan-out**: `WebSocketHub.broadcast(matchId, json, seq)` allocates a single immutable `TextMessage` per ball and reuses it across every connected client.

**Result**: strictly ordered, gap-free, duplicate-free delivery even when a fan drops off on 3G mid-over.

---

## 2. How We Stop the AI from Inventing Stats (Anti-Hallucination Guardrails)

Four defense-in-depth layers protect every AI feature in `AiService`:

1. **Strict Grounding Context Only**: Neither live commentary nor "Ask the match" receives open-ended cricket trivia. We serialize *only* deterministic SQL/Java aggregates computed by `ScorecardService` (exact batter runs, balls, 4s/6s, SR, bowler overs, wickets, economy, CRR, RRR, target, and stored ball events) into the LLM prompt.
2. **Deterministic Scope Guardrail & Refusal**: Questions asking about weather, forecasts, future winners, off-field trivia, or players not in the match hit our scope guardrail and return `refused: true` with an explicit explanation instead of guessing.
3. **Post-Generation Numeric Verification (`isGroundedNumbers`)**: Whenever Gemini returns an answer, we extract every numeric token from the response and verify it matches an exact figure (or rounded form) present in the authoritative `factsBlock`. If an LLM ever hallucinates a number, the response is rejected and falls back cleanly to our deterministic grounded engine.
4. **Non-Blocking Async Commentary**: Live ball broadcasts **never** wait on an external LLM call. Each delivery immediately carries a crisp, fact-grounded commentary line (`instantCommentary()`) and fans out over WebSocket in milliseconds. When `AI_API_KEY` is configured, `@Async("aiExecutor")` enriches that sentence in the background and patches clients with a `{"type": "commentary_update", "seq": N, ...}` event.

---

## 3. What Breaks First at 100,000 Concurrent Fans (and How We Fix It)

| Bottleneck | Why It Breaks First | Mitigation Path |
|---|---|---|
| **Single-JVM WebSocket memory & threads** | 100k TLS/WS sockets on 1 Spring Boot node exhausts file descriptors (`ulimit -n`), heap (~10–30 KB/socket ≈ 2–3 GB), and Tomcat worker threads. | Horizontal scale behind Nginx/ALB (e.g., 10–20 stateless WS nodes × 5k–10k connections each) connected via **Redis Pub/Sub** (implemented in `RealtimePublisher` and `docker-compose.yml`). Migrate heavy fan-out edge to Netty/WebFlux or a managed Go/Cloudflare WS gateway. |
| **Per-JVM rate limits** | In-memory `ConcurrentHashMap` rate limiting lets users send `N × 5` messages across `N` instances. | **Already fixed**: `RateLimiterService` runs an atomic **Redis Lua sliding-window sorted-set script** shared across all instances (`app-1`, `app-2`), with graceful in-memory fallback for local dev. |
| **Reconnect Thundering Herd (DB Replay)** | If an ISP blips and 30,000 fans reconnect simultaneously with `?since=N`, all 30k hit `SELECT * FROM ball_events` on PostgreSQL at once. | Keep the last 500 balls per match in a **Redis List / Stream** ring buffer (or local in-memory ring cache per node). Serve 99.9% of reconnect replays from RAM in <1 ms; fall back to PostgreSQL only for old `since` offsets. Add jitter to client exponential backoff. |
| **Global Prediction & Chat DB Writes** | 100k fans submitting predictions right before an over locks causes Postgres row contention and connection pool exhaustion. | Buffer chat/prediction writes through a **Kafka / Redis Stream** worker pool and cache `GET /leaderboard?scope=cycle` in Redis for 1–2s. |

---

## 4. Production Hardening Included

- **Cycle-scoped leaderboards**: `GET /api/matches/:id/leaderboard?scope=cycle` (default) reflects the active match cycle; `?scope=all` returns cumulative points across demo loops.
- **PWA & Background Push Ready**: Service worker (`sw.js`) caches the app shell + offline scorecard and handles `push` / `notificationclick` events; live wicket alerts route via `registration.showNotification(...)`.
- **Keyboard Accessibility**: Press `/` outside inputs to jump straight to "Ask the match", with full ARIA live regions and screen-reader labels.
- **Security Headers & Configurable CORS**: `X-Content-Type-Options`, `Referrer-Policy`, and `CORS_ALLOWED_ORIGINS` env override.
- **CI Workflow**: `.github/workflows/ci.yml` runs Maven tests and Python script syntax checks on every push/PR.
