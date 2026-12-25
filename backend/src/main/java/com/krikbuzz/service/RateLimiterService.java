package com.krikbuzz.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe sliding-window rate limiter enforcing 5 chat messages per 10 seconds per user.
 *
 * When krikbuzz.redis.enabled=true and Redis is reachable, executes an atomic Redis Lua
 * sliding-window sorted-set script shared across ALL horizontal app instances (app-1, app-2).
 * Falls back gracefully to an in-memory per-JVM deque for local H2 mode or transient errors.
 */
@Service
public class RateLimiterService {
    private static final Logger log = LoggerFactory.getLogger(RateLimiterService.class);

    private static final String REDIS_SLIDING_WINDOW_LUA = """
            local key = KEYS[1]
            local now = tonumber(ARGV[1])
            local window = tonumber(ARGV[2])
            local limit = tonumber(ARGV[3])
            local member = ARGV[4]

            redis.call('ZREMRANGEBYSCORE', key, '-inf', now - window)
            local count = redis.call('ZCARD', key)
            if count >= limit then
                local oldest = redis.call('ZRANGE', key, 0, 0, 'WITHSCORES')
                local retryAfter = window
                if oldest[2] then
                    retryAfter = math.max(100, (tonumber(oldest[2]) + window) - now)
                end
                return {0, 0, retryAfter}
            end
            redis.call('ZADD', key, now, member)
            redis.call('PEXPIRE', key, window)
            return {1, limit - count - 1, 0}
            """;

    private final int maxMessages;
    private final long windowMs;
    private final StringRedisTemplate redisTemplate;
    private final boolean redisEnabled;
    private final DefaultRedisScript<List> script;
    private final Map<String, Deque<Long>> buckets = new ConcurrentHashMap<>();

    @Autowired
    public RateLimiterService(
            @Value("${krikbuzz.rate-limit.chat-max-messages:5}") int maxMessages,
            @Value("${krikbuzz.rate-limit.chat-window-seconds:10}") int windowSeconds,
            @Value("${krikbuzz.redis.enabled:false}") boolean redisEnabled,
            @Autowired(required = false) StringRedisTemplate redisTemplate) {
        this.maxMessages = maxMessages;
        this.windowMs = windowSeconds * 1000L;
        this.redisEnabled = redisEnabled;
        this.redisTemplate = redisTemplate;
        this.script = new DefaultRedisScript<>();
        this.script.setScriptText(REDIS_SLIDING_WINDOW_LUA);
        this.script.setResultType(List.class);
    }

    /** Convenience constructor for unit tests without Redis. */
    public RateLimiterService(int maxMessages, int windowSeconds) {
        this(maxMessages, windowSeconds, false, null);
    }

    public RateLimitResult checkAndConsume(String key) {
        long now = System.currentTimeMillis();
        if (redisEnabled && redisTemplate != null) {
            try {
                String redisKey = "krikbuzz:rl:" + key;
                String member = now + ":" + UUID.randomUUID();
                @SuppressWarnings("unchecked")
                List<Long> res = (List<Long>) redisTemplate.execute(
                        script,
                        List.of(redisKey),
                        String.valueOf(now),
                        String.valueOf(windowMs),
                        String.valueOf(maxMessages),
                        member
                );
                if (res != null && res.size() >= 3) {
                    boolean allowed = res.get(0) == 1L;
                    int remaining = res.get(1).intValue();
                    long retryAfterMs = res.get(2);
                    return new RateLimitResult(allowed, remaining, retryAfterMs);
                }
            } catch (Exception e) {
                log.debug("Redis rate limiter fallback to in-memory for key {}: {}", key, e.getMessage());
            }
        }
        return checkAndConsumeAt(key, now);
    }

    public RateLimitResult checkAndConsumeAt(String key, long nowMs) {
        Deque<Long> timestamps = buckets.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            long cutoff = nowMs - windowMs;
            while (!timestamps.isEmpty() && timestamps.peekFirst() <= cutoff) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= maxMessages) {
                long oldest = timestamps.peekFirst() == null ? nowMs : timestamps.peekFirst();
                long retryAfterMs = Math.max(100, (oldest + windowMs) - nowMs);
                return new RateLimitResult(false, 0, retryAfterMs);
            }
            timestamps.addLast(nowMs);
            return new RateLimitResult(true, maxMessages - timestamps.size(), 0);
        }
    }

    public record RateLimitResult(boolean allowed, int remaining, long retryAfterMs) {}
}
