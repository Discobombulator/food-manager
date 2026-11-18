package ru.foodmanager.identity;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import ru.foodmanager.api.ApiException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Single-instance sliding windows; no submitted credentials are ever logged.
 */
@Component
public class AttemptLimiter {
    private final Map<String, Window> windows = new HashMap<>();
    private final Clock clock;
    @Value("${limits.login-per-account:5}")
    int accountMax;
    @Value("${limits.login-per-ip:30}")
    int ipMax;
    @Value("${limits.registration-per-ip:10}")
    int registrationMax;
    @Value("${limits.generation-per-user:10}")
    int generationMax;
    public AttemptLimiter(Clock clock) {
        this.clock = clock;
    }

    public synchronized Permit beginLogin(String login, String ip) {
        String l = "login:" + login.toLowerCase(Locale.ROOT), i = "ip:" + ip;
        check(l, accountMax, Duration.ofMinutes(15));
        check(i, ipMax, Duration.ofMinutes(15));
        windows.get(l).active()[0]++;
        windows.get(i).active()[0]++;
        return new Permit(l, i);
    }

    public synchronized void finishLogin(Permit p, boolean failed) {
        for (String key : List.of(p.loginKey(), p.ipKey())) {
            var w = windows.get(key);
            w.active()[0]--;
            if (failed) w.events().addLast(clock.instant());
        }
    }

    public synchronized void registration(String ip) {
        hit("registration:" + ip, registrationMax, Duration.ofHours(1));
    }

    public synchronized void generation(UUID user) {
        hit("generation:" + user, generationMax, Duration.ofMinutes(1));
    }

    private void hit(String key, int max, Duration duration) {
        check(key, max, duration);
        windows.get(key).events().addLast(clock.instant());
    }

    private void check(String key, int max, Duration duration) {
        var now = clock.instant();
        // All configured windows are <= 1 hour; bound cardinality and remove expired identities.
        if (windows.size() > 1000) windows.entrySet().removeIf(e -> e.getValue().active()[0] == 0 &&
                (e.getValue().events().isEmpty() || e.getValue().events().getLast().isBefore(now.minus(Duration.ofHours(1)))));
        if (windows.size() >= 50_000 && !windows.containsKey(key)) throw limited(60);
        var w = windows.computeIfAbsent(key, ignored -> new Window());
        while (!w.events().isEmpty() && !w.events().getFirst().isAfter(now.minus(duration))) w.events().removeFirst();
        if (w.events().size() + w.active()[0] >= max) {
            long wait = w.events().isEmpty() ? 5 : Math.max(1, Duration.between(now, w.events().getFirst().plus(duration)).toSeconds() + 1);
            throw limited(wait);
        }
    }

    private ApiException limited(long seconds) {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Слишком много попыток. Попробуйте позже.", Map.of("retryAfterSeconds", seconds));
    }

    private record Window(Deque<Instant> events, int[] active) {
        Window() {
            this(new ArrayDeque<>(), new int[1]);
        }
    }

    public record Permit(String loginKey, String ipKey) {
    }
}
