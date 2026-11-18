package ru.foodmanager.identity;

import org.junit.jupiter.api.Test;
import ru.foodmanager.api.ApiException;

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
