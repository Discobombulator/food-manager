package ru.foodmanager.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import ru.foodmanager.exception.ApiException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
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
    private final String loginKeySalt = UUID.randomUUID().toString();
    private final Map<String, Bucket> discoveryBuckets = new HashMap<>();
    private Instant nextDiscoveryCleanup = Instant.MIN;
    @Value("${limits.login-per-account:5}")
    int accountMax;
    @Value("${limits.login-per-ip:30}")
    int ipMax;
    @Value("${limits.registration-per-ip:10}")
    int registrationMax;
    @Value("${limits.generation-per-user:10}")
    int generationMax;
    @Value("${limits.guest-feed-per-minute:60}")
    int guestFeedRate;
    @Value("${limits.guest-feed-burst:20}")
    int guestFeedBurst;
    @Value("${limits.guest-recipe-per-minute:120}")
    int guestRecipeRate;
    public AttemptLimiter(Clock clock) {
        this.clock = clock;
    }

    public synchronized Permit beginLogin(String email, String ip) {
        String l = "login:" + loginKey(email), i = "ip:" + ip;
        check(l, accountMax, Duration.ofMinutes(15));
        check(i, ipMax, Duration.ofMinutes(15));
        windows.get(l).active()[0]++;
        windows.get(i).active()[0]++;
        return new Permit(l, i);
    }

    private String loginKey(String email) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update(loginKeySalt.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest(email.strip().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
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

    public synchronized void guestFeed(String ip) {
        takeDiscoveryToken("feed:" + ip, guestFeedRate, guestFeedBurst);
    }

    public synchronized void guestRecipe(String ip) {
        takeDiscoveryToken("recipe:" + ip, guestRecipeRate, guestRecipeRate);
    }

    private void takeDiscoveryToken(String key, int perMinute, int capacity) {
        if (perMinute < 1 || capacity < 1) throw new IllegalStateException("Discovery rate limits must be positive");
        var now = clock.instant();
        if (!now.isBefore(nextDiscoveryCleanup)) {
            discoveryBuckets.entrySet().removeIf(entry -> entry.getValue().at().isBefore(now.minusSeconds(3600)));
            nextDiscoveryCleanup = now.plusSeconds(60);
        }
        var previous = discoveryBuckets.get(key);
        if (previous == null && discoveryBuckets.size() >= 50_000) throw limited(60);
        var refillAt = previous == null || !now.isBefore(previous.at()) ? now : previous.at();
        double perSecond = perMinute / 60.0;
        double tokens = previous == null ? capacity : Math.min(capacity,
                previous.tokens() + Duration.between(previous.at(), refillAt).toMillis() / 1000.0 * perSecond);
        if (tokens < 1) throw limited(Math.max(1, (long) Math.ceil((1 - tokens) / perSecond)));
        discoveryBuckets.put(key, new Bucket(tokens - 1, refillAt));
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

    private record Bucket(double tokens, Instant at) {}
}
