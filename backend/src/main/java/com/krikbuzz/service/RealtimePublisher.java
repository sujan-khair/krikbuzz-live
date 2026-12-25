package com.krikbuzz.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.ws.WebSocketHub;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Publishes real-time match events to all local WebSocket clients AND (when
 * krikbuzz.redis.enabled=true) across Redis Pub/Sub so every Spring Boot
 * instance fans out every ball, chat, leaderboard, and summary event in <1s.
 *
 * Uses afterCommit synchronization when called inside @Transactional methods
 * so clients receiving an event immediately see committed state via REST.
 */
@Service
public class RealtimePublisher {
    private static final Logger log = LoggerFactory.getLogger(RealtimePublisher.class);

    private final WebSocketHub webSocketHub;
    private final ObjectMapper objectMapper;
    private final StringRedisTemplate redisTemplate;
    private final boolean redisEnabled;
    private final String redisChannel;
    private final String instanceId;

    public RealtimePublisher(
            WebSocketHub webSocketHub,
            ObjectMapper objectMapper,
            @Autowired(required = false) StringRedisTemplate redisTemplate,
            @Value("${krikbuzz.redis.enabled:false}") boolean redisEnabled,
            @Value("${krikbuzz.redis.channel:krikbuzz:events}") String redisChannel,
            @Value("${krikbuzz.instance-id:node-1}") String instanceId) {
        this.webSocketHub = webSocketHub;
        this.objectMapper = objectMapper;
        this.redisTemplate = redisTemplate;
        this.redisEnabled = redisEnabled;
        this.redisChannel = redisChannel;
        this.instanceId = instanceId;
    }

    public void publish(String matchId, Map<String, Object> payload) {
        publish(matchId, payload, extractSeqFromMap(payload));
    }

    public void publish(String matchId, Map<String, Object> payload, int seq) {
        try {
            String json = objectMapper.writeValueAsString(payload);
            // Always deliver immediately to local clients with typed seq (no JSON re-parse)
            webSocketHub.broadcast(matchId, json, seq);

            // Also publish to Redis so peer instances deliver to their connected fans
            if (redisEnabled && redisTemplate != null) {
                Map<String, Object> envelope = new LinkedHashMap<>();
                envelope.put("origin", instanceId);
                envelope.put("matchId", matchId);
                envelope.put("seq", seq);
                envelope.put("payload", json);
                redisTemplate.convertAndSend(redisChannel, objectMapper.writeValueAsString(envelope));
            }
        } catch (Exception e) {
            log.warn("Failed to publish realtime event for match {}: {}", matchId, e.getMessage());
        }
    }

    /**
     * Defers publish until the active Spring transaction commits so clients
     * reacting to a WebSocket message never read uncommitted/stale DB rows.
     */
    public void publishAfterCommit(String matchId, Map<String, Object> payload) {
        publishAfterCommit(matchId, payload, extractSeqFromMap(payload));
    }

    public void publishAfterCommit(String matchId, Map<String, Object> payload, int seq) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    publish(matchId, payload, seq);
                }
            });
        } else {
            publish(matchId, payload, seq);
        }
    }

    /** Invoked by RedisMessageListenerContainer when another instance publishes an event. */
    public void onRedisMessage(String rawEnvelope) {
        try {
            JsonNode node = objectMapper.readTree(rawEnvelope);
            String origin = node.path("origin").asText("");
            if (instanceId.equals(origin)) {
                return; // already fanned out locally
            }
            String matchId = node.path("matchId").asText("");
            String payload = node.path("payload").asText("");
            int seq = node.has("seq") ? node.get("seq").asInt(-1) : -1;
            if (!matchId.isEmpty() && !payload.isEmpty()) {
                webSocketHub.broadcast(matchId, payload, seq);
            }
        } catch (Exception e) {
            log.warn("Failed to process Redis Pub/Sub message: {}", e.getMessage());
        }
    }

    private int extractSeqFromMap(Map<String, Object> payload) {
        if (payload != null && "ball".equals(payload.get("type")) && payload.get("seq") instanceof Number n) {
            return n.intValue();
        }
        return -1;
    }
}
