package com.jack.publicform.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.jack.publicform.support.MutableClock;

class RateLimitServiceTest {

    private static final Duration WINDOW = Duration.ofSeconds(10);

    private MutableClock clock;
    private RateLimitService service;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-12-19T00:00:00Z"));
        service = new RateLimitService(clock);
    }

    @Test
    void allowsUpToLimitThenDeniesWithRetryAfter() {
        assertThat(service.tryAcquire("k", 3, WINDOW).allowed()).isTrue();
        assertThat(service.tryAcquire("k", 3, WINDOW).allowed()).isTrue();
        assertThat(service.tryAcquire("k", 3, WINDOW).allowed()).isTrue();

        RateLimitService.Decision denied = service.tryAcquire("k", 3, WINDOW);
        assertThat(denied.allowed()).isFalse();
        assertThat(denied.retryAfterSeconds()).isBetween(1L, 10L);

        clock.advance(Duration.ofSeconds(9));
        assertThat(service.tryAcquire("k", 3, WINDOW).allowed()).isFalse();

        clock.advance(Duration.ofSeconds(1));
        assertThat(service.tryAcquire("k", 3, WINDOW).allowed()).isTrue();
    }

    @Test
    void retryAfterReflectsOldestEntryInWindow() {
        assertThat(service.tryAcquire("k", 1, WINDOW).allowed()).isTrue();

        clock.advance(Duration.ofSeconds(4));
        RateLimitService.Decision denied = service.tryAcquire("k", 1, WINDOW);
        assertThat(denied.allowed()).isFalse();
        assertThat(denied.retryAfterSeconds()).isEqualTo(6L);
    }

    @Test
    void keysAreIndependent() {
        assertThat(service.tryAcquire("ip-1:slug-a", 1, WINDOW).allowed()).isTrue();
        assertThat(service.tryAcquire("ip-1:slug-a", 1, WINDOW).allowed()).isFalse();
        assertThat(service.tryAcquire("ip-1:slug-b", 1, WINDOW).allowed()).isTrue();
        assertThat(service.tryAcquire("ip-2:slug-a", 1, WINDOW).allowed()).isTrue();
    }

    @Test
    void entriesExpireOneByOneInSlidingWindow() {
        assertThat(service.tryAcquire("k", 2, WINDOW).allowed()).isTrue();
        clock.advance(Duration.ofSeconds(4));
        assertThat(service.tryAcquire("k", 2, WINDOW).allowed()).isTrue();
        clock.advance(Duration.ofSeconds(6));
        // The entry from t=0 has expired, the one from t=4s is still inside the window.
        assertThat(service.tryAcquire("k", 2, WINDOW).allowed()).isTrue();
        assertThat(service.tryAcquire("k", 2, WINDOW).allowed()).isFalse();
        clock.advance(Duration.ofSeconds(4));
        assertThat(service.tryAcquire("k", 2, WINDOW).allowed()).isTrue();
    }

    @Test
    void resetClearsAllWindows() {
        assertThat(service.tryAcquire("k", 1, WINDOW).allowed()).isTrue();
        assertThat(service.tryAcquire("k", 1, WINDOW).allowed()).isFalse();

        service.reset();

        assertThat(service.tryAcquire("k", 1, WINDOW).allowed()).isTrue();
    }
}
