package com.jack.publicform.security;

import java.time.Clock;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Service;

import com.jack.publicform.config.PortalProperties;

/**
 * In-memory account lockout: after N consecutive bad-password attempts a username is
 * temporarily locked regardless of the source IP.
 */
@Service
public class LoginThrottleService {

    private static final int MAX_KEYS = 10_000;

    private final Clock clock;
    private final int threshold;
    private final Duration duration;
    private final ConcurrentHashMap<String, Attempts> attempts = new ConcurrentHashMap<>();

    public LoginThrottleService(Clock clock, PortalProperties properties) {
        this.clock = clock;
        this.threshold = properties.security().lockoutThreshold();
        this.duration = properties.security().lockoutDuration();
    }

    private static final class Attempts {
        int failures;
        long lockedUntilMillis;
        long lastFailureMillis;
    }

    public boolean isLocked(String username) {
        Attempts a = attempts.get(key(username));
        if (a == null) {
            return false;
        }
        synchronized (a) {
            return a.lockedUntilMillis > clock.millis();
        }
    }

    public void recordFailure(String username) {
        long now = clock.millis();
        if (attempts.size() > MAX_KEYS) {
            evictStale(now);
        }
        Attempts a = attempts.computeIfAbsent(key(username), k -> new Attempts());
        synchronized (a) {
            if (a.lockedUntilMillis > now) {
                return;
            }
            if (a.lockedUntilMillis != 0) {
                a.lockedUntilMillis = 0;
                a.failures = 0;
            }
            a.failures++;
            a.lastFailureMillis = now;
            if (a.failures >= threshold) {
                a.lockedUntilMillis = now + duration.toMillis();
                a.failures = 0;
            }
        }
    }

    public void reset(String username) {
        attempts.remove(key(username));
    }

    public void clear() {
        attempts.clear();
    }

    private static String key(String username) {
        return username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
    }

    private void evictStale(long now) {
        attempts.entrySet().removeIf(e -> {
            Attempts a = e.getValue();
            synchronized (a) {
                return a.lockedUntilMillis <= now && now - a.lastFailureMillis > duration.toMillis();
            }
        });
    }
}
