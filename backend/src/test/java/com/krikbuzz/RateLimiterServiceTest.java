package com.krikbuzz;

import com.krikbuzz.service.RateLimiterService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RateLimiterServiceTest {

    @Test
    void enforcesFiveMessagesPerTenSecondsSlidingWindow() {
        RateLimiterService limiter = new RateLimiterService(5, 10);
        long t0 = 1_000_000L;

        for (int i = 0; i < 5; i++) {
            assertTrue(limiter.checkAndConsumeAt("user:1", t0 + i * 100L).allowed());
        }
        // 6th message inside 10s window must be rejected
        assertFalse(limiter.checkAndConsumeAt("user:1", t0 + 1000L).allowed());

        // After window expires, sending is allowed again
        assertTrue(limiter.checkAndConsumeAt("user:1", t0 + 10_001L).allowed());
    }
}
