package ru.foodmanager.discovery;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import ru.foodmanager.api.ApiException;
import ru.foodmanager.calculation.MealCalculation;
import ru.foodmanager.catalog.CatalogRepository;
import ru.foodmanager.catalog.CatalogRepository.Component;
import ru.foodmanager.catalog.CatalogRepository.Recipe;
import ru.foodmanager.profile.ProfileService;
import ru.foodmanager.planning.PlanGenerator.MealType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

@Service
public class DiscoveryService {
    private final CatalogRepository catalog;
    private final ProfileService profiles;
    private final EligibilityService eligibility;
    private final JdbcClient jdbc;
    private final ReactionRepository reactions;
    private final Clock clock;
    private final boolean mixedFeedEnabled;
    private final byte[] cursorSecret = new java.security.SecureRandom().generateSeed(32);
    public DiscoveryService(CatalogRepository catalog, ProfileService profiles, EligibilityService eligibility, JdbcClient jdbc,
                            ReactionRepository reactions,
                            Clock clock, @Value("${discovery.mixed-feed-enabled:true}") boolean mixedFeedEnabled) {
        this.catalog = catalog;
        this.profiles = profiles;
        this.eligibility = eligibility;
        this.jdbc = jdbc;
        this.reactions = reactions;
        this.clock = clock;
        this.mixedFeedEnabled = mixedFeedEnabled;
    }

    public static EligibilityService.Restrictions restrictions(ProfileService.Profile p) {
        return p == null
                ? new EligibilityService.Restrictions(Set.of(), Set.of())
                : new EligibilityService.Restrictions(new HashSet<>(p.allergenIds()), new HashSet<>(p.excludedIngredientIds()));
    }

    static String encode(String value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    static String decode(String value) {
        if (value.length() > 1024) throw new IllegalArgumentException();
        return new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
    }

    public static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Объект не найден");
    }

    public Decisions decisions(UUID user) {
        return reactions.decisions(user);
    }

    public int score(Recipe recipe, ProfileService.Profile profile) {
        return (int) profile.preferenceTagIds().stream().filter(recipe.tags()::contains).count();
    }

    public DishView view(Recipe r, ProfileService.Profile profile, Decisions decisions, boolean details) {
        return view(r, profile, decisions, details, false);
    }

    public DishView historicalView(Recipe r, ProfileService.Profile profile, Decisions decisions) {
        return view(r, profile, decisions, true, true);
    }

    private DishView view(Recipe r, ProfileService.Profile profile, Decisions decisions, boolean details, boolean historical) {
        var checked = historical ? eligibility.evaluateHistorical(r.eligibility(), restrictions(profile)) : eligibility.evaluate(r.eligibility(), restrictions(profile));
        BigDecimal cost = null;
        if (!r.ingredients().isEmpty() && r.ingredients().stream().allMatch(i -> i.price100g() != null)) {
            cost = r.ingredients().stream().map(i -> i.grams().multiply(i.price100g()).divide(new BigDecimal("100")))
                    .reduce(BigDecimal.ZERO, BigDecimal::add).multiply(new BigDecimal("100")).divide(r.yieldGrams(), 8, RoundingMode.HALF_UP);
        }
        return new DishView(r.dishId(), r.id(), r.name(), r.description(), r.difficulty(), r.cookMinutes(), r.yieldGrams(), r.defaultPortionGrams(),
                r.nutrition(), cost, r.imagePath(), r.imageAlt(), r.mealTypes(), decisions.reactions().get(r.dishId()), decisions.favorites().contains(r.dishId()),
                checked, details ? r.ingredients() : List.of(), details ? catalog.steps(r.id()) : List.of(), r.nutritionBasis(),
                null, null, null, details ? allergens(r) : List.of());
    }

    private List<RecipeAllergen> allergens(Recipe recipe) {
        var ingredients = recipe.ingredients().stream().map(Component::id).distinct().toList();
        if (ingredients.isEmpty()) return List.of();
        return jdbc.sql("""
                SELECT a.name, CASE WHEN bool_or(ia.presence='CONTAINS')
                       THEN 'CONTAINS' ELSE 'MAY_CONTAIN' END AS presence
                FROM ingredient_allergens ia JOIN allergens a ON a.id=ia.allergen_id
                WHERE ia.ingredient_id IN (:ingredients)
                GROUP BY a.id, a.name
                ORDER BY a.name, a.id
                """).param("ingredients", ingredients).query(RecipeAllergen.class).list();
    }

    public record RecipeAllergen(String name, String presence) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<DishView> list(UUID user, String mode, String reaction, String cursor, int limit) {
        if (limit < 1 || limit > 50) throw new IllegalArgumentException();
        if (reaction != null && !Set.of("LIKE", "SKIP").contains(reaction)) throw new IllegalArgumentException();
        var p = profiles.get(user);
        var restrictions = restrictions(p);
        var decisions = decisions(user);
        var at = clock.instant();
        var world = catalog.loadForSelection(at);
        var recipes = new HashMap<>(world.current());
        world.versions().values().forEach(r -> recipes.putIfAbsent(r.dishId(), r));
        var all = recipes.values().stream().filter(r -> switch (mode) {
            case "favorites" -> decisions.favorites().contains(r.dishId());
            case "history" ->
                    decisions.reactions().containsKey(r.dishId()) && (reaction == null || reaction.equals(decisions.reactions().get(r.dishId())));
            default -> throw new IllegalArgumentException();
        }).sorted(Comparator.comparing((Recipe r) -> (mode.equals("favorites") ? decisions.favoriteTimes() : decisions.reactionTimes()).get(r.dishId())).reversed().thenComparing(r -> r.dishId().toString())).toList();
        int start = 0;
        if (cursor != null && !cursor.isBlank()) {
            String[] parts = decode(cursor).split(":", -1);
            if (parts.length != 4 || !parts[0].equals(mode + Objects.toString(reaction, "")))
                throw new IllegalArgumentException();
            if (!parts[1].equals(Long.toString(p.restrictionsRevision())))
                throw new ApiException(HttpStatus.CONFLICT, "FEED_CHANGED", "Настройки изменились, обновите список");
            UUID after = UUID.fromString(parts[3]);
            int index = -1;
            for (int i = 0; i < all.size(); i++) if (all.get(i).dishId().equals(after)) index = i;
            if (index < 0)
                throw new ApiException(HttpStatus.CONFLICT, "FEED_CHANGED", "Список изменился, обновите его");
            else start = index + 1;
        }
        int end = Math.min(start + limit, all.size());
        var selected = all.subList(start, end);
        var full = selected.isEmpty() ? null : catalog.loadHistorical(at, selected.stream().map(Recipe::id).collect(java.util.stream.Collectors.toSet()));
        var items = selected.stream().map(r -> view(full.versions().get(r.id()), p, decisions, false)).toList();
        String next = end < all.size() ? encode(mode + Objects.toString(reaction, "") + ":" + p.restrictionsRevision() + ":0:" + all.get(end - 1).dishId()) : null;
        String empty = items.isEmpty() ? (recipes.values().stream().anyMatch(r -> eligibility.evaluate(r.eligibility(), restrictions).eligible()) ? "ALL_REVIEWED" : "NO_ELIGIBLE_DISHES") : null;
        return new Page<>(items, next, p.restrictionsRevision(), empty);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<DishView> accountFeed(UUID user, String cursor, int limit, MealType previous) {
        if (limit < 1 || limit > 50) throw new IllegalArgumentException();
        var profile = profiles.get(user);
        var decisions = decisions(user);
        Instant at = clock.instant();
        var world = catalog.loadForSelection(at);
        byte[] seed = new byte[16];
        int offset = 0;
        String fingerprint = null;
        BitSet excludedAtStart = new BitSet();
        String cursorVersion = mixedFeedEnabled ? "mixed2" : "ordered2";
        if (cursor == null || cursor.isBlank()) {
            java.util.concurrent.ThreadLocalRandom.current().nextBytes(seed);
        } else {
            var parts = decode(cursor).split("\\|", -1);
            if (parts.length != 8 || !parts[0].equals(cursorVersion)) throw feedChanged();
            String payload = String.join("|", Arrays.copyOf(parts, 7));
            if (!MessageDigest.isEqual(parts[7].getBytes(StandardCharsets.UTF_8),
                    cursorSignature(profile.id(), payload).getBytes(StandardCharsets.UTF_8))) throw feedChanged();
            if (!parts[1].equals(Long.toString(profile.restrictionsRevision()))) throw feedChanged();
            seed = HexFormat.of().parseHex(parts[2]);
            previous = parts[3].isEmpty() ? null : MealType.valueOf(parts[3]);
            offset = Integer.parseInt(parts[4]);
            excludedAtStart = BitSet.valueOf(Base64.getUrlDecoder().decode(parts[5]));
            fingerprint = parts[6];
            if (seed.length != 16 || offset < 0) throw feedChanged();
        }
        var rules = restrictions(profile);
        var candidates = feedMetadata().stream().filter(entry -> world.current().containsKey(entry.id()))
                .map(entry -> candidate(entry, world.current().get(entry.id()), profile))
                .filter(entry -> eligibility.evaluate(entry.value().eligibility(), rules).eligible())
                .toList();
        var baseline = new ArrayList<MixedFeedOrder.Candidate<Recipe>>(candidates.size());
        // Candidates are in discovery-key order. The signed bitmap keeps the starting order
        // stable while decisions from this and other tabs still filter every page.
        for (int i = 0; i < candidates.size(); i++) {
            var entry = candidates.get(i);
            if (fingerprint == null && decisions.reactions().containsKey(entry.value().dishId())) excludedAtStart.set(i);
            if (!excludedAtStart.get(i)) baseline.add(entry);
        }
        long catalogRevision = catalogRevision();
        String currentFingerprint = catalogRevision + "." + fingerprint(candidates, baseline, profile);
        if (fingerprint != null && !fingerprint.equals(currentFingerprint)) throw feedChanged();
        var ordered = ordered(baseline, seed, previous);
        if (offset > ordered.size()) throw new IllegalArgumentException();
        var selected = new ArrayList<MixedFeedOrder.Candidate<Recipe>>();
        var positions = new ArrayList<Integer>();
        int position = offset;
        while (position < ordered.size() && selected.size() < limit) {
            var entry = ordered.get(position++);
            if (!decisions.reactions().containsKey(entry.value().dishId())) {
                selected.add(entry);
                positions.add(position);
            }
        }
        String cursorPrefix = cursorVersion + "|" + profile.restrictionsRevision() + "|"
                + HexFormat.of().formatHex(seed) + "|" + Objects.toString(previous, "") + "|";
        String cursorSuffix = "|" + Base64.getUrlEncoder().withoutPadding().encodeToString(excludedAtStart.toByteArray())
                + "|" + currentFingerprint;
        String next = null;
        for (int index = position; index < ordered.size(); index++) {
            if (!decisions.reactions().containsKey(ordered.get(index).value().dishId())) {
                next = signedCursor(profile.id(), cursorPrefix, position, cursorSuffix);
                break;
            }
        }
        var full = selected.isEmpty() ? null : catalog.loadHistorical(at, selected.stream()
                .map(entry -> entry.value().id()).collect(java.util.stream.Collectors.toSet()));
        var items = new ArrayList<DishView>(selected.size());
        for (int i = 0; i < selected.size(); i++) {
            var entry = selected.get(i);
            var card = view(full.versions().get(entry.value().id()), profile, decisions, false);
            items.add(card.withFeedMetadata(entry.key(), entry.type(),
                    signedCursor(profile.id(), cursorPrefix, positions.get(i), cursorSuffix)));
        }
        var available = EnumSet.noneOf(MealType.class);
        candidates.stream().filter(entry -> !decisions.reactions().containsKey(entry.value().dishId()))
                .forEach(entry -> available.add(entry.type()));
        long discoveryRevision = jdbc.sql("SELECT discovery_revision FROM users WHERE id=:id")
                .param("id", profile.id()).query(Long.class).single();
        return new Page<>(items, next, profile.restrictionsRevision(),
                items.isEmpty() ? (candidates.isEmpty() ? "NO_ELIGIBLE_DISHES" : "ALL_REVIEWED") : null,
                "account", algorithmVersion(), catalogRevision, discoveryRevision, available, next == null,
                signedCursor(profile.id(), cursorPrefix, offset, cursorSuffix));
    }

    private String signedCursor(UUID user, String prefix, int position, String suffix) {
        String payload = prefix + position + suffix;
        return encode(payload + "|" + cursorSignature(user, payload));
    }

    private String cursorSignature(UUID user, String payload) {
        try {
            var mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(cursorSecret, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal((user + "|" + payload).getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public GuestPage guestPage(String seed, long expiresAt, String cursor, int limit,
                               List<GuestImportService.Reaction> reactions, MealType lastDisplayedType) {
        var at = clock.instant();
        if (expiresAt <= at.getEpochSecond())
            throw new ApiException(HttpStatus.GONE, "GUEST_EXPIRED", "Срок хранения гостевого выбора истёк");
        if (expiresAt - at.getEpochSecond() > 259200 || limit < 1 || limit > 50) throw new IllegalArgumentException();
        var excluded = new HashSet<Long>();
        for (var reaction : reactions)
            if (!excluded.add(reaction.discoveryKey())) throw new IllegalArgumentException("Duplicate discovery key");
        var world = catalog.loadForSelection(at);
        var candidates = feedMetadata().stream().filter(entry -> world.current().containsKey(entry.id()))
                .map(entry -> candidate(entry, world.current().get(entry.id()), null))
                .filter(entry -> eligibility.evaluate(entry.value().eligibility(), restrictions(null)).eligible()).toList();
        long revision = catalogRevision();
        String prefix = algorithmVersion() + "|" + seed + "|" + expiresAt + "|" + revision + "." + fingerprint(candidates, candidates, null) + "|";
        int position = 0;
        Set<Long> initialExclusions = excluded;
        String encodedExclusions = packGuestExclusions(excluded);
        if (cursor != null) {
            if (cursor.length() > 4096) throw new IllegalArgumentException();
            String[] fields = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8).split("\\|", -1);
            if (fields.length != 8 || !String.join("|", Arrays.copyOf(fields, 4)).concat("|").equals(prefix))
                throw feedChanged();
            String payload = String.join("|", Arrays.copyOf(fields, 7));
            if (!MessageDigest.isEqual(fields[7].getBytes(StandardCharsets.UTF_8),
                    cursorSignature(null, payload).getBytes(StandardCharsets.UTF_8))) throw feedChanged();
            position = Integer.parseInt(fields[4]);
            lastDisplayedType = fields[5].isEmpty() ? null : MealType.valueOf(fields[5]);
            encodedExclusions = fields[6];
            initialExclusions = unpackGuestExclusions(encodedExclusions);
            if (!excluded.containsAll(initialExclusions)) throw feedChanged();
        }
        String suffix = "|" + Objects.toString(lastDisplayedType, "") + "|" + encodedExclusions;
        var baseline = new ArrayList<MixedFeedOrder.Candidate<Recipe>>();
        for (var candidate : candidates)
            if (!initialExclusions.contains(candidate.key())) baseline.add(candidate);
        var ordered = ordered(baseline, HexFormat.of().parseHex(seed), lastDisplayedType);
        if (position < 0 || position > ordered.size()) throw new IllegalArgumentException();
        String resume = signedCursor(null, prefix, position, suffix);
        var selected = new ArrayList<MixedFeedOrder.Candidate<Recipe>>();
        var positions = new ArrayList<Integer>();
        while (position < ordered.size() && selected.size() < limit) {
            var entry = ordered.get(position++);
            if (excluded.contains(entry.key())) continue;
            selected.add(entry);
            positions.add(position);
        }
        boolean exhausted = ordered.subList(position, ordered.size()).stream().allMatch(entry -> excluded.contains(entry.key()));
        var full = selected.isEmpty() ? null : catalog.loadHistorical(at,
                selected.stream().map(entry -> entry.value().id()).collect(java.util.stream.Collectors.toSet()));
        var decisions = new Decisions(Map.of(), Set.of(), Map.of(), Map.of());
        var items = new ArrayList<GuestCard>();
        for (int i = 0; i < selected.size(); i++) {
            var entry = selected.get(i);
            var recipe = view(full.versions().get(entry.value().id()), null, decisions, false);
            items.add(new GuestCard(entry.key(), entry.type(), recipe, signedCursor(null, prefix, positions.get(i), suffix)));
        }
        var available = EnumSet.noneOf(MealType.class);
        candidates.stream().filter(entry -> !excluded.contains(entry.key())).forEach(entry -> available.add(entry.type()));
        return new GuestPage("guest", algorithmVersion(), revision, List.copyOf(items),
                exhausted ? null : items.getLast().cursorAfter(), available, exhausted,
                items.isEmpty() ? (candidates.isEmpty() ? "NO_ELIGIBLE_DISHES" : "ALL_REVIEWED") : null, resume);
    }

    private static String packGuestExclusions(Set<Long> excluded) {
        var bytes = java.nio.ByteBuffer.allocate(excluded.size() * Integer.BYTES);
        excluded.stream().sorted().forEach(key -> bytes.putInt(Math.toIntExact(key)));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.array());
    }

    private static Set<Long> unpackGuestExclusions(String encoded) {
        var bytes = java.nio.ByteBuffer.wrap(Base64.getUrlDecoder().decode(encoded));
        if (bytes.remaining() > 512 * Integer.BYTES || bytes.remaining() % Integer.BYTES != 0)
            throw new IllegalArgumentException();
        var keys = new HashSet<Long>();
        while (bytes.hasRemaining()) keys.add((long) bytes.getInt());
        return keys;
    }

    private String algorithmVersion() {
        return mixedFeedEnabled ? "mixed-feed-v1" : "ordered-feed-v1";
    }

    private List<MixedFeedOrder.Candidate<Recipe>> ordered(List<MixedFeedOrder.Candidate<Recipe>> candidates,
                                                           byte[] seed, MealType previous) {
        if (mixedFeedEnabled) return MixedFeedOrder.order(candidates, seed, previous);
        return candidates.stream()
                .sorted(Comparator.<MixedFeedOrder.Candidate<Recipe>>comparingInt(MixedFeedOrder.Candidate::preferenceScore)
                        .reversed().thenComparing(entry -> entry.value().dishId().toString()))
                .toList();
    }

    private long catalogRevision() {
        return jdbc.sql("SELECT catalog_revision FROM catalog_state WHERE id=1").query(Long.class).single();
    }

    private static String fingerprint(List<MixedFeedOrder.Candidate<Recipe>> candidates,
                                      List<MixedFeedOrder.Candidate<Recipe>> baseline, ProfileService.Profile profile) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            var eligibleKeys = baseline.stream().map(MixedFeedOrder.Candidate::key).collect(java.util.stream.Collectors.toSet());
            for (var entry : candidates) {
                var value = entry.key() + ":" + entry.type() + ":" + entry.preferenceScore() + ":"
                        + entry.value().id() + ":" + eligibleKeys.contains(entry.key()) + ";";
                digest.update(value.getBytes(StandardCharsets.UTF_8));
            }
            if (profile != null) profile.preferenceTagIds().stream().sorted()
                    .forEach(id -> digest.update(id.toString().getBytes(StandardCharsets.UTF_8)));
            return HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ApiException feedChanged() {
        return new ApiException(HttpStatus.CONFLICT, "FEED_CHANGED", "Подбор изменился, обновите список");
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DishView detail(UUID user, UUID dish) {
        var world = catalog.load(clock.instant());
        var recipe = world.current().get(dish);
        if (recipe == null)
            recipe = world.versions().values().stream().filter(r -> r.dishId().equals(dish)).findFirst().orElseThrow(DiscoveryService::notFound);
        return view(recipe, profiles.get(user), decisions(user), true);
    }

    @Transactional
    public Map<String, Object> react(UUID user, UUID dish, String reaction, Boolean favorite) {
        reactions.lockAccount(user);
        if (!jdbc.sql("SELECT EXISTS(SELECT 1 FROM dishes WHERE id=:id)").param("id", dish).query(Boolean.class).single())
            throw notFound();
        if (Boolean.TRUE.equals(favorite)) reaction = "LIKE";
        if (reaction != null && !Set.of("LIKE", "SKIP").contains(reaction)) throw new IllegalArgumentException();
        int changed = 0;
        if (favorite == null && reaction == null) {
            changed += reactions.remove(user, dish);
        } else if (reaction != null) {
            changed += reactions.write(user, dish, reaction);
        }
        if (Boolean.TRUE.equals(favorite))
            changed += reactions.addFavorite(user, dish);
        if (Boolean.FALSE.equals(favorite) || "SKIP".equals(reaction) || (favorite == null && reaction == null))
            changed += reactions.removeFavorite(user, dish);
        if (changed > 0)
            reactions.incrementRevision(user);
        var result = decisions(user);
        var response = new HashMap<String, Object>();
        response.put("reaction", result.reactions().get(dish));
        response.put("favorite", result.favorites().contains(dish));
        return response;
    }

    public record DishView(UUID id, UUID versionId, String name, String description, int difficulty, int cookMinutes,
                           BigDecimal yieldGrams, BigDecimal defaultPortionGrams,
                           MealCalculation.Nutrition nutrition100g,
                           BigDecimal cost100g, String imagePath, String imageAlt, Set<?> mealTypes,
                           String reaction, boolean favorite, EligibilityService.Result eligibility,
                           List<Component> ingredients, List<String> steps, String nutritionBasis,
                           Long discoveryKey, MealType primaryFeedType, String cursorAfter,
                           List<RecipeAllergen> allergens) {
        DishView withFeedMetadata(long key, MealType type, String cursor) {
            return new DishView(id, versionId, name, description, difficulty, cookMinutes, yieldGrams,
                    defaultPortionGrams, nutrition100g, cost100g, imagePath, imageAlt, mealTypes, reaction,
                    favorite, eligibility, ingredients, steps, nutritionBasis, key, type, cursor, allergens);
        }
    }

    public record Page<T>(List<T> items, String nextCursor, long restrictionsRevision, String emptyReason,
                          String mode, String algorithmVersion, Long catalogRevision, Long discoveryRevision,
                          Set<MealType> availableTypes, Boolean exhausted, String resumeCursor) {
        public Page(List<T> items, String nextCursor, long restrictionsRevision, String emptyReason) {
            this(items, nextCursor, restrictionsRevision, emptyReason, null, null, null, null, null, null, null);
        }
    }

    public record Decisions(Map<UUID, String> reactions, Set<UUID> favorites, Map<UUID, Instant> reactionTimes,
                            Map<UUID, Instant> favoriteTimes) {
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DishView guestRecipe(UUID dish) {
        var world = catalog.load(clock.instant());
        var empty = new Decisions(Map.of(), Set.of(), Map.of(), Map.of());
        var recipe = world.current().get(dish);
        if (recipe == null || !eligibility.evaluate(recipe.eligibility(), restrictions(null)).eligible())
            throw notFound();
        return view(recipe, null, empty, true);
    }

    private List<FeedMetadata> feedMetadata() {
        return jdbc.sql("SELECT id, discovery_key, primary_feed_type FROM dishes WHERE active ORDER BY discovery_key")
                .query((rs, row) -> new FeedMetadata(rs.getObject("id", UUID.class), rs.getLong("discovery_key"),
                        rs.getString("primary_feed_type")))
                .list();
    }

    private MixedFeedOrder.Candidate<Recipe> candidate(FeedMetadata entry, Recipe recipe, ProfileService.Profile profile) {
        var type = entry.type() == null ? recipe.mealTypes().stream().min(Comparator.naturalOrder()).orElseThrow()
                : MealType.valueOf(entry.type());
        return new MixedFeedOrder.Candidate<>(entry.key(), type, profile == null ? 0 : score(recipe, profile), recipe);
    }

    private record FeedMetadata(UUID id, long key, String type) {}

    public record GuestCard(long discoveryKey, MealType primaryFeedType, DishView dish, String cursorAfter) {}
    public record GuestPage(String mode, String algorithmVersion, long catalogRevision, List<GuestCard> items,
                            String nextCursor, Set<MealType> availableTypes, boolean exhausted, String emptyReason,
                            String resumeCursor) {}
}
