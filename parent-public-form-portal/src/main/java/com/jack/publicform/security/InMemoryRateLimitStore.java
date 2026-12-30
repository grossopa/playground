package com.jack.publicform.security;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-process sliding-window store. Suitable for a single instance; counters are lost on restart
 * and are not shared between replicas.
 */
public class InMemoryRateLimitStore implements RateLimitStore {

    private static final int MAX_KEYS = 50_000;

    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    private static final class Window {
        final ArrayDeque<Long> timestamps = new ArrayDeque<>();
        volatile long windowMillis;
    }

    @Override
    public RateLimitService.Decision tryAcquire(String key, int limit, Duration duration, long now) {
        long windowMillis = Math.max(1L, duration.toMillis());
        if (windows.size() >= MAX_KEYS) {
            evictStale(now);
        }
        Window window = windows.get(key);
        if (window == null) {
            if (windows.size() >= MAX_KEYS) {
                return new RateLimitService.Decision(false, Math.max(1L, duration.toSeconds()));
            }
            window = windows.computeIfAbsent(key, k -> new Window());
        }
        synchronized (window) {
            window.windowMillis = windowMillis;
            while (!window.timestamps.isEmpty() && window.timestamps.peekFirst() <= now - windowMillis) {
                window.timestamps.pollFirst();
            }
            if (window.timestamps.size() >= limit) {
                long retryMillis = window.timestamps.peekFirst() + windowMillis - now;
                return new RateLimitService.Decision(false, Math.max(1L, (retryMillis + 999) / 1000));
            }
            window.timestamps.addLast(now);
            return new RateLimitService.Decision(true, 0);
        }
    }

    private void evictStale(long now) {
        windows.entrySet().removeIf(entry -> {
            Window w = entry.getValue();
            synchronized (w) {
                Long newest = w.timestamps.peekLast();
                return newest == null || newest <= now - w.windowMillis;
            }
        });
    }

    @Override
    public void reset() {
        windows.clear();
    }
}
