package com.jack.publicform.security;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;

/**
 * Redis-backed sliding-window store for multi-replica deployments. Each key is a sorted set of
 * request timestamps scored in epoch milliseconds; the script runs atomically on the server and
 * uses the caller-supplied clock ({@code nowMillis}) so tests can drive time deterministically.
 */
public class RedisRateLimitStore implements RateLimitStore {

    private static final String KEY_PREFIX = "portal:ratelimit:";

    private static final RedisScript<Long> SCRIPT = new DefaultRedisScript<>("""
            local key = KEYS[1]
            local now = tonumber(ARGV[1])
            local window = tonumber(ARGV[2])
            local limit = tonumber(ARGV[3])
            redis.call('ZREMRANGEBYSCORE', key, '-inf', now - window)
            if redis.call('ZCARD', key) < limit then
              redis.call('ZADD', key, now, ARGV[4])
              redis.call('PEXPIRE', key, window)
              return 0
            end
            local oldest = redis.call('ZRANGE', key, 0, 0, 'WITHSCORES')
            return tonumber(oldest[2]) + window - now
            """, Long.class);

    private final StringRedisTemplate template;

    public RedisRateLimitStore(StringRedisTemplate template) {
        this.template = template;
    }

    @Override
    public RateLimitService.Decision tryAcquire(String key, int limit, Duration window, long nowMillis) {
        long windowMillis = Math.max(1L, window.toMillis());
        Long retryMillis = template.execute(SCRIPT, List.of(KEY_PREFIX + key),
                Long.toString(nowMillis), Long.toString(windowMillis), Integer.toString(limit),
                UUID.randomUUID().toString());
        if (retryMillis == null) {
            throw new IllegalStateException("Redis rate limit script returned no result");
        }
        if (retryMillis <= 0) {
            return new RateLimitService.Decision(true, 0);
        }
        return new RateLimitService.Decision(false, Math.max(1L, (retryMillis + 999) / 1000));
    }

    @Override
    public void reset() {
        // KEYS is acceptable here: reset() is a test helper, never called on the request path.
        Set<String> keys = template.keys(KEY_PREFIX + "*");
        if (keys != null && !keys.isEmpty()) {
            template.delete(keys);
        }
    }
}
