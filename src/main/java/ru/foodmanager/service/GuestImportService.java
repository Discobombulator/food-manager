package ru.foodmanager.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.foodmanager.dto.GuestReaction;
import ru.foodmanager.exception.ApiException;
import ru.foodmanager.repository.CatalogRepository;
import ru.foodmanager.repository.GuestImportRepository;
import ru.foodmanager.repository.ReactionRepository;
import ru.foodmanager.service.ProfileService;
import ru.foodmanager.service.discovery.DiscoveryService;
import ru.foodmanager.service.discovery.EligibilityService;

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
    private final GuestImportRepository imports;
    private final ObjectMapper json;
    private final CatalogRepository catalog;
    private final EligibilityService eligibility;
    private final ProfileService profiles;
    private final Clock clock;
    private final ReactionRepository reactions;

    public GuestImportService(GuestImportRepository imports, ObjectMapper json, CatalogRepository catalog,
                              EligibilityService eligibility, ProfileService profiles, Clock clock, ReactionRepository reactions) {
        this.imports = imports;
        this.json = json;
        this.catalog = catalog;
        this.eligibility = eligibility;
        this.profiles = profiles;
        this.clock = clock;
        this.reactions = reactions;
    }

    @Transactional
    public Report transfer(UUID user, Request request) {
        var ordered = GuestReaction.decode(request.reactions(), request.packedReactions()).stream()
                .sorted(Comparator.comparingLong(GuestReaction::discoveryKey)).toList();
        if (ordered.isEmpty()) throw ApiException.invalidGuestState();
        if (ordered.stream().map(GuestReaction::discoveryKey).distinct().count() != ordered.size())
            throw ApiException.invalidGuestState();
        String hash = hash(request, ordered);
        reactions.lockAccount(user);
        var receipt = imports.receipt(user, request.requestKey());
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
            throw new ApiException(HttpStatus.GONE, "GUEST_STATE_EXPIRED", "Срок хранения гостевого выбора истёк");
        if (request.expiresAt() - seconds > 259200) throw ApiException.invalidGuestState();
        var profile = profiles.get(user);
        if (!profile.onboardingCompleted())
            throw new ApiException(HttpStatus.CONFLICT, "ONBOARDING_REQUIRED", "Завершите анкету перед переносом");
        var restrictions = DiscoveryService.restrictions(profile);
        var world = catalog.loadForSelection(now);
        var keys = new HashMap<Long, GuestImportRepository.DishKey>();
        imports.dishes(ordered.stream().map(GuestReaction::discoveryKey).toList())
                .forEach(key -> keys.put(key.key(), key));
        int added = 0, existing = 0, unknown = 0, inactive = 0, ineligible = 0;
        for (var reaction : ordered) {
            var key = keys.get(reaction.discoveryKey());
            if (key == null) { unknown++; continue; }
            var recipe = world.current().get(key.id());
            if (!key.active() || recipe == null) { inactive++; continue; }
            if (!eligibility.evaluate(recipe, restrictions).eligible()) { ineligible++; continue; }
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
            imports.saveReceipt(user, request.requestKey(), hash, json.writeValueAsString(report));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot write guest import receipt", e);
        }
        return report;
    }

    private static String hash(Request request, List<GuestReaction> ordered) {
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
                          @Size(min = 1, max = 512) List<@NotNull @Valid GuestReaction> reactions,
                          @Size(min = 1, max = 512) List<@NotNull @Min(5) @Max(4294967295L) Long> packedReactions) {}
    public record Report(int added, int existing, int rejected, Rejections reasons) {}
    public record Rejections(int unknown, int inactive, int ineligible) {}
}
