package com.jack.publicform.security;

import java.time.Clock;
import java.time.Duration;

/**
 * Sliding-window rate limiter keyed by caller identity. Delegates counter storage to a
 * {@link RateLimitStore}: in-memory by default, Redis when running multiple replicas.
 */
public class RateLimitService {

    private final Clock clock;
    private final RateLimitStore store;

    public RateLimitService(Clock clock) {
        this(clock, new InMemoryRateLimitStore());
    }

    public RateLimitService(Clock clock, RateLimitStore store) {
        this.clock = clock;
        this.store = store;
    }

    public record Decision(boolean allowed, long retryAfterSeconds) {
    }

    public Decision tryAcquire(String key, int limit, Duration duration) {
        return store.tryAcquire(key, limit, duration, clock.millis());
    }

    public void reset() {
        store.reset();
    }
}
