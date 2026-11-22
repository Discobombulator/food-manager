package ru.foodmanager.discovery;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.foodmanager.api.ApiException;
import ru.foodmanager.catalog.CatalogRepository;
import ru.foodmanager.profile.ProfileService;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service
public class GuestImportService {
    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final CatalogRepository catalog;
    private final EligibilityService eligibility;
    private final ProfileService profiles;
    private final Clock clock;
    private final ReactionRepository reactions;

    public GuestImportService(JdbcClient jdbc, ObjectMapper json, CatalogRepository catalog,
                              EligibilityService eligibility, ProfileService profiles, Clock clock, ReactionRepository reactions) {
        this.jdbc = jdbc;
        this.json = json;
        this.catalog = catalog;
        this.eligibility = eligibility;
        this.profiles = profiles;
        this.clock = clock;
        this.reactions = reactions;
    }

    @Transactional
    public Report transfer(UUID user, Request request) {
        var ordered = request.reactions().stream().sorted(Comparator.comparingLong(Reaction::discoveryKey)).toList();
        if (ordered.stream().map(Reaction::discoveryKey).distinct().count() != ordered.size())
            throw new IllegalArgumentException("Duplicate discovery key");
        String hash = hash(request, ordered);
        reactions.lockAccount(user);
        var receipt = jdbc.sql("""
                SELECT request_hash, report::text FROM user_import_requests WHERE user_id=:user AND request_key=:key
                """).param("user", user).param("key", request.requestKey())
                .query((rs, row) -> new Receipt(rs.getString(1), rs.getString(2))).optional();
        if (receipt.isPresent()) {
            if (!receipt.get().hash().equals(hash))
                throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT", "Ключ уже использован для другого набора");
            try {
                return json.readValue(receipt.get().report(), Report.class);
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Cannot read guest import receipt", e);
            }
        }

        var now = clock.instant();
        long seconds = now.getEpochSecond();
        if (request.expiresAt() <= seconds)
            throw new ApiException(HttpStatus.GONE, "GUEST_EXPIRED", "Срок хранения гостевого выбора истёк");
        if (request.expiresAt() - seconds > 259200) throw new IllegalArgumentException("Invalid guest expiry");
        var profile = profiles.get(user);
        if (!profile.onboardingCompleted())
            throw new ApiException(HttpStatus.CONFLICT, "ONBOARDING_REQUIRED", "Завершите анкету перед переносом");
        var restrictions = DiscoveryService.restrictions(profile);
        var world = catalog.loadForSelection(now);
        var keys = new HashMap<Long, DishKey>();
        jdbc.sql("SELECT discovery_key,id,active FROM dishes WHERE discovery_key IN (:keys)")
                .param("keys", ordered.stream().map(Reaction::discoveryKey).toList())
                .query((rs, row) -> new DishKey(rs.getLong(1), rs.getObject(2, UUID.class), rs.getBoolean(3)))
                .list().forEach(key -> keys.put(key.key(), key));
        int added = 0, existing = 0, unknown = 0, inactive = 0, ineligible = 0;
        for (var reaction : ordered) {
            var key = keys.get(reaction.discoveryKey());
            if (key == null) { unknown++; continue; }
            var recipe = world.current().get(key.id());
            if (!key.active() || recipe == null) { inactive++; continue; }
            if (!eligibility.evaluate(recipe.eligibility(), restrictions).eligible()) { ineligible++; continue; }
            int inserted = reactions.insertIfAbsent(user, key.id(), reaction.state() == 1 ? "SKIP" : "LIKE");
            if (inserted == 0) { existing++; continue; }
            added++;
            if (reaction.state() == 3) {
                reactions.addFavorite(user, key.id());
            }
        }
        if (added > 0)
            reactions.incrementRevision(user);
        var report = new Report(added, existing, unknown + inactive + ineligible, new Rejections(unknown, inactive, ineligible));
        try {
            jdbc.sql("""
                    INSERT INTO user_import_requests(user_id,request_key,request_hash,report)
                    VALUES (:user,:key,:hash,CAST(:report AS jsonb))
                    """).param("user", user).param("key", request.requestKey()).param("hash", hash)
                    .param("report", json.writeValueAsString(report)).update();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot write guest import receipt", e);
        }
        return report;
    }

    private static String hash(Request request, List<Reaction> ordered) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update(Long.toString(request.expiresAt()).getBytes(StandardCharsets.UTF_8));
            for (var reaction : ordered) {
                String entry = ";" + reaction.discoveryKey() + ":" + reaction.state();
                digest.update(entry.getBytes(StandardCharsets.UTF_8));
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public record Request(@NotNull UUID requestKey, @Min(1) long expiresAt,
                          @NotNull @Size(min = 1, max = 512) List<@NotNull @Valid Reaction> reactions) {}
    public record Reaction(@Min(1) @Max(1073741823) long discoveryKey, @Min(1) @Max(3) int state) {}
    public record Report(int added, int existing, int rejected, Rejections reasons) {}
    public record Rejections(int unknown, int inactive, int ineligible) {}
    private record Receipt(String hash, String report) {}
    private record DishKey(long key, UUID id, boolean active) {}
}
