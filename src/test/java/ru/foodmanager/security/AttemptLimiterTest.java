package ru.foodmanager.security;

import org.junit.jupiter.api.Test;
import ru.foodmanager.exception.ApiException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.*;

class AttemptLimiterTest {
    private AttemptLimiter limiter() {
        var limiter = new AttemptLimiter(Clock.fixed(Instant.parse("2026-11-12T00:00:00Z"), ZoneOffset.UTC));
        limiter.accountMax = 5;
        limiter.ipMax = 30;
        limiter.registrationMax = 10;
        limiter.generationMax = 10;
        return limiter;
    }

    @Test
    void failuresAreNormalizedAndReturnRetryAfter() {
        var l = limiter();
        for (int i = 0; i < 5; i++) l.finishLogin(l.beginLogin("User", "127.0.0.1"), true);
        assertThatThrownBy(() -> l.beginLogin("USER", "other-ip")).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.code()).isEqualTo("RATE_LIMITED");
            assertThat(e.details()).containsKey("retryAfterSeconds");
        });
    }

    @Test
    void guestFeedAllowsBurstAndRefillsWithoutAffectingOtherBuckets() {
        var now = new java.util.concurrent.atomic.AtomicReference<>(Instant.parse("2026-11-20T00:00:00Z"));
        var limiter = new AttemptLimiter(new Clock() {
            public Instant instant() { return now.get(); }
            public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            public Clock withZone(java.time.ZoneId zone) { return Clock.fixed(instant(), zone); }
        });
        limiter.guestFeedRate = 60;
        limiter.guestFeedBurst = 20;
        limiter.guestRecipeRate = 120;
        for (int i = 0; i < 20; i++) limiter.guestFeed("first");
        assertThatThrownBy(() -> limiter.guestFeed("first")).isInstanceOfSatisfying(ApiException.class, error -> {
            assertThat(error.status().value()).isEqualTo(429);
            assertThat(error.details()).containsEntry("retryAfterSeconds", 1L);
        });
        limiter.guestFeed("second");
        limiter.guestRecipe("first");
        now.updateAndGet(value -> value.plusSeconds(1));
        limiter.guestFeed("first");
        assertThatThrownBy(() -> limiter.guestFeed("first")).isInstanceOf(ApiException.class);
    }

    @Test
    void successesDoNotConsumeFailureQuota() {
        var l = limiter();
        for (int i = 0; i < 20; i++) l.finishLogin(l.beginLogin("user", "ip"), false);
        assertThatCode(() -> l.beginLogin("user", "ip")).doesNotThrowAnyException();
    }

    @Test
    void concurrentAttemptsReserveCapacity() {
        var l = limiter();
        for (int i = 0; i < 5; i++) l.beginLogin("user", "ip");
        assertThatThrownBy(() -> l.beginLogin("user", "ip")).isInstanceOf(ApiException.class);
    }
}
