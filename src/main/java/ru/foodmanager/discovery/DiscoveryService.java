package ru.foodmanager.discovery;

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

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

@Service
public class DiscoveryService {
    private final CatalogRepository catalog;
    private final ProfileService profiles;
    private final EligibilityService eligibility;
    private final JdbcClient jdbc;
    private final Clock clock;
    public DiscoveryService(CatalogRepository catalog, ProfileService profiles, EligibilityService eligibility, JdbcClient jdbc, Clock clock) {
        this.catalog = catalog;
        this.profiles = profiles;
        this.eligibility = eligibility;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public static EligibilityService.Restrictions restrictions(ProfileService.Profile p) {
        return new EligibilityService.Restrictions(new HashSet<>(p.allergenIds()), new HashSet<>(p.excludedIngredientIds()));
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
        var reactions = new HashMap<UUID, String>();
        var reactionTimes = new HashMap<UUID, Instant>();
        var favoriteTimes = new HashMap<UUID, Instant>();
        jdbc.sql("SELECT dish_id,reaction,updated_at FROM user_dish_reactions WHERE user_id=:id").param("id", user)
                .query((rs, row) -> {
                    var id = rs.getObject("dish_id", UUID.class);
                    reactions.put(id, rs.getString("reaction"));
                    reactionTimes.put(id, rs.getTimestamp("updated_at").toInstant());
                    return 0;
                }).list();
        jdbc.sql("SELECT dish_id,created_at FROM favorites WHERE user_id=:id").param("id", user)
                .query((rs, row) -> {
                    favoriteTimes.put(rs.getObject("dish_id", UUID.class), rs.getTimestamp("created_at").toInstant());
                    return 0;
                }).list();
        return new Decisions(reactions, favoriteTimes.keySet(), reactionTimes, favoriteTimes);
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
                checked, details ? r.ingredients() : List.of(), details ? catalog.steps(r.id()) : List.of(), r.nutritionBasis());
    }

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
        if (!mode.equals("feed")) world.versions().values().forEach(r -> recipes.putIfAbsent(r.dishId(), r));
        var all = recipes.values().stream().filter(r -> switch (mode) {
            case "feed" ->
                    !decisions.reactions().containsKey(r.dishId()) && eligibility.evaluate(r.eligibility(), restrictions).eligible();
            case "favorites" -> decisions.favorites().contains(r.dishId());
            case "history" ->
                    decisions.reactions().containsKey(r.dishId()) && (reaction == null || reaction.equals(decisions.reactions().get(r.dishId())));
            default -> throw new IllegalArgumentException();
        }).sorted(mode.equals("feed") ? Comparator.comparingInt((Recipe r) -> score(r, p)).reversed().thenComparing(r -> r.dishId().toString()) :
                Comparator.comparing((Recipe r) -> (mode.equals("favorites") ? decisions.favoriteTimes() : decisions.reactionTimes()).get(r.dishId())).reversed().thenComparing(r -> r.dishId().toString())).toList();
        int start = 0;
        if (cursor != null && !cursor.isBlank()) {
            String[] parts = decode(cursor).split(":", -1);
            if (parts.length != 4 || !parts[0].equals(mode + Objects.toString(reaction, "")))
                throw new IllegalArgumentException();
            if (!parts[1].equals(Long.toString(p.restrictionsRevision())))
                throw new ApiException(HttpStatus.CONFLICT, "FEED_CHANGED", "Настройки изменились, обновите список");
            UUID after = UUID.fromString(parts[3]);
            int lastScore = Integer.parseInt(parts[2]);
            if (mode.equals("feed") && recipes.containsKey(after) && score(recipes.get(after), p) != lastScore)
                throw new ApiException(HttpStatus.CONFLICT, "FEED_CHANGED", "Каталог изменился, обновите список");
            int index = -1;
            for (int i = 0; i < all.size(); i++) if (all.get(i).dishId().equals(after)) index = i;
            // A reacted-to card disappears from feed: seek by its stable preference score and UUID.
            if (index < 0 && mode.equals("feed")) {
                var anchor = recipes.get(after);
                if (anchor == null)
                    throw new ApiException(HttpStatus.CONFLICT, "FEED_CHANGED", "Каталог изменился, обновите список");
                var order = Comparator.comparingInt((Recipe r) -> score(r, p)).reversed().thenComparing(r -> r.dishId().toString());
                start = (int) all.stream().takeWhile(r -> order.compare(r, anchor) <= 0).count();
            } else if (index < 0)
                throw new ApiException(HttpStatus.CONFLICT, "FEED_CHANGED", "Список изменился, обновите его");
            else start = index + 1;
        }
        int end = Math.min(start + limit, all.size());
        var selected = all.subList(start, end);
        var full = selected.isEmpty() ? null : catalog.loadHistorical(at, selected.stream().map(Recipe::id).collect(java.util.stream.Collectors.toSet()));
        var items = selected.stream().map(r -> view(full.versions().get(r.id()), p, decisions, false)).toList();
        String next = end < all.size() ? encode(mode + Objects.toString(reaction, "") + ":" + p.restrictionsRevision() + ":" + (mode.equals("feed") ? score(all.get(end - 1), p) : 0) + ":" + all.get(end - 1).dishId()) : null;
        String empty = items.isEmpty() ? (recipes.values().stream().anyMatch(r -> eligibility.evaluate(r.eligibility(), restrictions).eligible()) ? "ALL_REVIEWED" : "NO_ELIGIBLE_DISHES") : null;
        return new Page<>(items, next, p.restrictionsRevision(), empty);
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
        jdbc.sql("SELECT id FROM users WHERE id=:id FOR UPDATE").param("id", user).query(UUID.class).single();
        if (!jdbc.sql("SELECT EXISTS(SELECT 1 FROM dishes WHERE id=:id)").param("id", dish).query(Boolean.class).single())
            throw notFound();
        if (Boolean.TRUE.equals(favorite)) reaction = "LIKE";
        if (reaction != null && !Set.of("LIKE", "SKIP").contains(reaction)) throw new IllegalArgumentException();
        if (favorite == null && reaction == null) {
            jdbc.sql("DELETE FROM user_dish_reactions WHERE user_id=:u AND dish_id=:d").param("u", user).param("d", dish).update();
        } else if (reaction != null) {
            jdbc.sql("INSERT INTO user_dish_reactions(user_id,dish_id,reaction) VALUES (:u,:d,:r) ON CONFLICT(user_id,dish_id) DO UPDATE SET reaction=excluded.reaction,updated_at=now()")
                    .param("u", user).param("d", dish).param("r", reaction).update();
        }
        if (Boolean.TRUE.equals(favorite))
            jdbc.sql("INSERT INTO favorites(user_id,dish_id) VALUES (:u,:d) ON CONFLICT DO NOTHING").param("u", user).param("d", dish).update();
        if (Boolean.FALSE.equals(favorite) || "SKIP".equals(reaction) || (favorite == null && reaction == null))
            jdbc.sql("DELETE FROM favorites WHERE user_id=:u AND dish_id=:d").param("u", user).param("d", dish).update();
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
                           List<Component> ingredients, List<String> steps, String nutritionBasis) {
    }

    public record Page<T>(List<T> items, String nextCursor, long restrictionsRevision, String emptyReason) {
    }

    public record Decisions(Map<UUID, String> reactions, Set<UUID> favorites, Map<UUID, Instant> reactionTimes,
                            Map<UUID, Instant> favoriteTimes) {
    }
}
