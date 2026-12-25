package com.krikbuzz.ws;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.dto.MatchDtos.BallDto;
import com.krikbuzz.dto.MatchDtos.ScorecardDto;
import com.krikbuzz.service.MatchService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class MatchWebSocketHandler extends TextWebSocketHandler {
    private static final Logger log = LoggerFactory.getLogger(MatchWebSocketHandler.class);

    private final WebSocketHub hub;
    private final MatchService matchService;
    private final ObjectMapper objectMapper;

    public MatchWebSocketHandler(WebSocketHub hub, MatchService matchService, ObjectMapper objectMapper) {
        this.hub = hub;
        this.matchService = matchService;
        this.objectMapper = objectMapper;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        URI uri = session.getUri();
        Map<String, String> params = uri == null ? Map.of() :
                UriComponentsBuilder.fromUri(uri).build().getQueryParams().toSingleValueMap();

        String matchId = params.getOrDefault("matchId", "demo");
        int since = 0;
        if (params.containsKey("since")) {
            try {
                since = Math.max(0, Integer.parseInt(params.get("since")));
            } catch (NumberFormatException ignored) {}
        }

        // 1. Register immediately in REPLAYING mode so concurrent live balls are buffered
        WebSocketHub.SessionState state = hub.register(matchId, session);

        try {
            // 2. Fetch authoritative missed balls from persistent DB
            List<BallDto> missed = matchService.getBallsSince(matchId, since);
            ScorecardDto scorecard = matchService.getScorecard(matchId);

            // 3. Prepare ordered typed ReplayItems matching contract: {"type":"ball","seq":N,...}
            List<WebSocketHub.ReplayItem> replayItems = new ArrayList<>(missed.size());
            for (BallDto b : missed) {
                Map<String, Object> msg = new LinkedHashMap<>();
                msg.put("type", "ball");
                msg.put("seq", b.seq());
                msg.put("matchId", b.matchId());
                msg.put("replay", true);
                msg.put("ball", b);
                replayItems.add(new WebSocketHub.ReplayItem(b.seq(), objectMapper.writeValueAsString(msg)));
            }

            // 4. Send initial snapshot metadata + scorecard BEFORE switching live
            Map<String, Object> welcome = new LinkedHashMap<>();
            welcome.put("type", "snapshot");
            welcome.put("matchId", matchId);
            welcome.put("replayedCount", missed.size());
            welcome.put("since", since);
            welcome.put("scorecard", scorecard);
            hub.sendDirect(state, objectMapper.writeValueAsString(welcome));

            // 5. Replay missed balls in ascending seq order, drain pending live buffer, go LIVE
            hub.replayItemsAndActivate(state, replayItems, since);

            log.debug("WS connected matchId={} since={} replayed={} active={}",
                    matchId, since, missed.size(), hub.getActiveConnectionCount(matchId));
        } catch (Exception e) {
            log.warn("WS setup failed for session {}: {}", session.getId(), e.getMessage());
            hub.unregister(session);
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        String payload = message.getPayload();
        if ("ping".equalsIgnoreCase(payload.trim())) {
            try {
                session.sendMessage(new TextMessage("{\"type\":\"pong\"}"));
            } catch (Exception ignored) {}
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        hub.unregister(session);
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        hub.unregister(session);
    }
}
