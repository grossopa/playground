package com.jack.publicform.security;

import java.time.Duration;

/**
 * Storage backend for the sliding-window counters behind {@link RateLimitService}.
 */
public interface RateLimitStore {

    RateLimitService.Decision tryAcquire(String key, int limit, Duration window, long nowMillis);

    /** Clears all counters (test helper). */
    void reset();
}
