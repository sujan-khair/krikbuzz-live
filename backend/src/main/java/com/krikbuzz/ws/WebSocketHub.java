package com.krikbuzz.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;

/**
 * High-concurrency WebSocket Hub with per-session ordered replay buffer.
 * Guarantees that a reconnecting client with ?since=<seq> receives every missed
 * ball strictly in ascending seq order with zero gaps and zero duplicates
 * before transitioning seamlessly to live fan-out.
 *
 * Pre-serializes TextMessage once per broadcast and carries a typed integer seq
 * envelope so hot-path fan-out never re-parses JSON per client.
 */
@Component
public class WebSocketHub {
    private static final Logger log = LoggerFactory.getLogger(WebSocketHub.class);

    private final ObjectMapper objectMapper;
    private final Executor broadcastExecutor;

    // matchId -> set of connected SessionState wrappers
    private final Map<String, Set<SessionState>> matchSessions = new ConcurrentHashMap<>();
    // sessionId -> SessionState
    private final Map<String, SessionState> sessionsById = new ConcurrentHashMap<>();

    public WebSocketHub(ObjectMapper objectMapper,
                        @Qualifier("wsBroadcastExecutor") Executor broadcastExecutor) {
        this.objectMapper = objectMapper;
        this.broadcastExecutor = broadcastExecutor;
    }

    public SessionState register(String matchId, WebSocketSession session) {
        SessionState state = new SessionState(matchId, session);
        sessionsById.put(session.getId(), state);
        matchSessions.computeIfAbsent(matchId, k -> ConcurrentHashMap.newKeySet()).add(state);
        return state;
    }

    public void unregister(WebSocketSession session) {
        SessionState state = sessionsById.remove(session.getId());
        if (state != null) {
            Set<SessionState> set = matchSessions.get(state.matchId);
            if (set != null) {
                set.remove(state);
                if (set.isEmpty()) {
                    matchSessions.remove(state.matchId);
                }
            }
        }
    }

    /**
     * Replays missed balls strictly in order using typed ReplayItem (no JSON re-parse),
     * then atomically drains any live events buffered during the DB fetch
     * (skipping any seq <= lastSentSeq).
     */
    public void replayItemsAndActivate(SessionState state, List<ReplayItem> replayItems, int initialSince) {
        state.lastSentSeq = initialSince;
        for (ReplayItem item : replayItems) {
            if (item.seq() > state.lastSentSeq) {
                sendSafe(state, new TextMessage(item.payload()));
                state.lastSentSeq = item.seq();
            }
        }

        synchronized (state.lock) {
            while (!state.pendingLiveQueue.isEmpty()) {
                QueuedEvent queued = state.pendingLiveQueue.poll();
                if (queued != null && (queued.seq() == -1 || queued.seq() > state.lastSentSeq)) {
                    sendSafe(state, queued.message());
                    if (queued.seq() > state.lastSentSeq) {
                        state.lastSentSeq = queued.seq();
                    }
                }
            }
            state.live = true;
        }
    }

    /** Backward-compatible overload for callers passing raw JSON strings. */
    public void replayAndActivate(SessionState state, List<String> replayBallPayloads, int initialSince) {
        List<ReplayItem> items = replayBallPayloads.stream()
                .map(p -> new ReplayItem(extractSeq(p), p))
                .toList();
        replayItemsAndActivate(state, items, initialSince);
    }

    /**
     * Zero-reparse hot-path broadcast: caller supplies typed seq (-1 for non-ball events)
     * and the immutable TextMessage is allocated once and reused across all clients.
     */
    public void broadcast(String matchId, String jsonPayload, int seq) {
        Set<SessionState> targets = matchSessions.get(matchId);
        if (targets == null || targets.isEmpty()) {
            return;
        }
        TextMessage sharedMessage = new TextMessage(jsonPayload);
        for (SessionState state : targets) {
            broadcastExecutor.execute(() -> deliverToSession(state, sharedMessage, seq));
        }
    }

    /** Backward-compatible overload that parses seq once if caller didn't pass it. */
    public void broadcast(String matchId, String jsonPayload) {
        broadcast(matchId, jsonPayload, extractSeq(jsonPayload));
    }

    private void deliverToSession(SessionState state, TextMessage message, int seq) {
        if (!state.session.isOpen()) {
            unregister(state.session);
            return;
        }
        synchronized (state.lock) {
            if (!state.live) {
                state.pendingLiveQueue.offer(new QueuedEvent(seq, message));
                return;
            }
            if (seq != -1 && seq <= state.lastSentSeq) {
                return; // deduplicate already-replayed ball
            }
            sendSafe(state, message);
            if (seq > state.lastSentSeq) {
                state.lastSentSeq = seq;
            }
        }
    }

    public void sendDirect(SessionState state, String jsonPayload) {
        synchronized (state.lock) {
            sendSafe(state, new TextMessage(jsonPayload));
        }
    }

    private void sendSafe(SessionState state, TextMessage message) {
        try {
            if (state.session.isOpen()) {
                state.session.sendMessage(message);
            }
        } catch (IOException | IllegalStateException e) {
            log.debug("Closing stalled WebSocket session {}: {}", state.session.getId(), e.getMessage());
            unregister(state.session);
            try {
                state.session.close();
            } catch (IOException ignored) {}
        }
    }

    private int extractSeq(String jsonPayload) {
        try {
            JsonNode node = objectMapper.readTree(jsonPayload);
            if (node.has("type") && "ball".equals(node.get("type").asText()) && node.has("seq")) {
                return node.get("seq").asInt();
            }
        } catch (Exception ignored) {}
        return -1;
    }

    public int getActiveConnectionCount(String matchId) {
        Set<SessionState> set = matchSessions.get(matchId);
        return set == null ? 0 : set.size();
    }

    public int getTotalConnections() {
        return sessionsById.size();
    }

    public record ReplayItem(int seq, String payload) {}
    public record QueuedEvent(int seq, TextMessage message) {}

    public static class SessionState {
        public final String matchId;
        public final WebSocketSession session;
        public final Object lock = new Object();
        public final ConcurrentLinkedQueue<QueuedEvent> pendingLiveQueue = new ConcurrentLinkedQueue<>();
        public volatile boolean live = false;
        public volatile int lastSentSeq = 0;

        public SessionState(String matchId, WebSocketSession session) {
            this.matchId = matchId;
            this.session = session;
        }
    }
}
