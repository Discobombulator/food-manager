package ru.foodmanager.planning;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import ru.foodmanager.api.ApiException;
import ru.foodmanager.calculation.MealCalculation;
import ru.foodmanager.calculation.MealCalculation.Ingredient;
import ru.foodmanager.calculation.MealCalculation.Nutrition;
import ru.foodmanager.calculation.MealCalculation.ShoppingItem;
import ru.foodmanager.calculation.MealCalculation.Snapshot;
import ru.foodmanager.catalog.CatalogRepository;
import ru.foodmanager.catalog.CatalogRepository.Component;
import ru.foodmanager.catalog.CatalogRepository.Recipe;
import ru.foodmanager.catalog.CatalogRepository.World;
import ru.foodmanager.discovery.DiscoveryService;
import ru.foodmanager.discovery.EligibilityService;
import ru.foodmanager.profile.ProfileService;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;

import static ru.foodmanager.planning.PlanGenerator.*;

@Service
public class PlanningService {
    private final JdbcTemplate batchJdbc;
    private final JdbcClient jdbc;
    private final CatalogRepository catalog;
    private final ProfileService profiles;
    private final DiscoveryService discovery;
    private final EligibilityService eligibility;
    private final PlanGenerator generator;
    private final Clock clock;

    public PlanningService(JdbcClient jdbc, JdbcTemplate batchJdbc, CatalogRepository catalog, ProfileService profiles, DiscoveryService discovery,
                           EligibilityService eligibility, PlanGenerator generator, Clock clock) {
        this.batchJdbc = batchJdbc;
        this.jdbc = jdbc;
        this.catalog = catalog;
        this.profiles = profiles;
        this.discovery = discovery;
        this.eligibility = eligibility;
        this.generator = generator;
        this.clock = clock;
    }

    private static void revision(Plan plan, long expected) {
        if (expected != plan.revision())
            throw new ApiException(HttpStatus.CONFLICT, "VERSION_CONFLICT", "Меню изменено в другой вкладке. Обновите его.");
    }

    private static ApiException conflict() {
        return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "RESTRICTION_CONFLICT", "Блюдо не подходит под ограничения или больше недоступно для выбора");
    }

    private static Totals zero() {
        return new Totals(new Nutrition(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO), BigDecimal.ZERO);
    }

    private static Totals add(Totals a, Totals b) {
        return new Totals(a.nutrition().plus(b.nutrition()), a.cost().add(b.cost()));
    }

    private static String hash(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private List<Recipe> allowed(UUID user, ProfileService.Profile profile, World world) {
        var decisions = discovery.decisions(user);
        return world.current().values().stream().filter(r -> "LIKE".equals(decisions.reactions().get(r.dishId())))
                .filter(r -> eligibility.evaluate(r.eligibility(), DiscoveryService.restrictions(profile)).eligible()).toList();
    }

    @Transactional(readOnly = true)
    public Readiness readiness(UUID user) {
        var profile = profiles.get(user);
        var candidates = allowed(user, profile, catalog.load(clock.instant()));
        var counts = new EnumMap<MealType, Integer>(MealType.class);
        for (var meal : MealType.values())
            counts.put(meal, (int) candidates.stream().filter(r -> r.mealTypes().contains(meal)).count());
        var missing = counts.entrySet().stream().filter(e -> e.getValue() == 0).map(Map.Entry::getKey).toList();
        return new Readiness(counts, missing, missing.isEmpty() && profile.onboardingCompleted());
    }

    @Transactional
    public Generated generate(UUID user, LocalDate start, int days, UUID requestKey) {
        lockUser(user);
        if (start == null || days < 1 || days > 7 || requestKey == null) throw new IllegalArgumentException();
        String hash = hash(start + "|" + days);
        var existing = jdbc.sql("SELECT id,request_hash FROM meal_plans WHERE user_id=:user AND request_key=:key")
                .param("user", user).param("key", requestKey).query((rs, row) -> Map.entry(rs.getObject("id", UUID.class), rs.getString("request_hash"))).optional();
        if (existing.isPresent()) {
            if (!hash.equals(existing.get().getValue()))
                throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT", "Этот ключ использован для другого запроса");
            return new Generated(read(user, existing.get().getKey()), true);
        }
        var today = LocalDate.now(clock);
        if (start.isBefore(today) || start.isAfter(today.plusDays(365)))
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Дата должна быть в пределах ближайшего года");
        var profile = profiles.get(user);
        if (!profile.onboardingCompleted())
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "ONBOARDING_REQUIRED", "Сначала завершите анкету");
        var world = catalog.load(clock.instant());
        var allowed = allowed(user, profile, world);
        long seed = new SecureRandom().nextLong();
        PlanGenerator.Generated generated;
        try {
            generated = generator.generate(days, seed, allowed.stream().map(r -> new Candidate(r.dishId(), r.id(), r.mealTypes(), discovery.score(r, profile))).toList());
        } catch (InsufficientCandidates e) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INSUFFICIENT_CANDIDATES", e.getMessage(),
                    Map.of("missingMealTypes", e.missingMealTypes(), "candidateCounts", e.counts()));
        }
        UUID plan = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO meal_plans(id,user_id,start_date,days_count,restrictions_revision,algorithm_version,seed,request_key,request_hash)
                        VALUES (:id,:user,:start,:days,:restrictions,:algorithm,:seed,:key,:hash)
                        """).param("id", plan).param("user", user).param("start", start).param("days", days).param("restrictions", profile.restrictionsRevision())
                .param("algorithm", ALGORITHM_VERSION).param("seed", seed).param("key", requestKey).param("hash", hash).update();
        for (var selection : generated.items()) {
            var recipe = world.versions().get(selection.candidate().versionId());
            UUID item = UUID.randomUUID();
            jdbc.sql("INSERT INTO meal_plan_items(id,plan_id,day_index,meal_type,dish_version_id,portion_grams) VALUES (:id,:plan,:day,:meal,:version,:portion)")
                    .param("id", item).param("plan", plan).param("day", selection.dayIndex()).param("meal", selection.mealType().name())
                    .param("version", recipe.id()).param("portion", recipe.defaultPortionGrams()).update();
            writeSnapshots(item, MealCalculation.snapshot(recipe.pricedIngredients(), recipe.yieldGrams(), recipe.defaultPortionGrams()));
        }
        return new Generated(read(user, plan), false);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public View read(UUID user, UUID id) {
        var plan = plan(user, id, false);
        var items = items(id);
        var world = catalog.loadHistorical(clock.instant(), items.stream().map(Item::versionId).collect(java.util.stream.Collectors.toSet()));
        var profile = profiles.get(user);
        var snapshots = snapshots(id);
        var seen = new HashSet<UUID>();
        var views = new ArrayList<ItemView>();
        var dayTotals = new LinkedHashMap<Integer, Totals>();
        Totals total = zero();
        boolean conflicts = false;
        for (var item : items) {
            var recipe = world.versions().get(item.versionId());
            if (recipe == null) throw new IllegalStateException("Historical recipe missing");
            var check = eligibility.evaluateHistorical(recipe.eligibility(), DiscoveryService.restrictions(profile));
            var rows = snapshots.getOrDefault(item.id(), List.of());
            var nutrition = recipe.nutrition().forPortion(item.portionGrams());
            var cost = MealCalculation.cost(rows);
            views.add(new ItemView(item.id(), item.dayIndex(), item.mealType(), recipe.dishId(), recipe.id(), recipe.name(), recipe.imagePath(),
                    item.portionGrams(), recipe.nutrition(), nutrition, cost, rows, !seen.add(recipe.dishId()), check.reasons()));
            var sum = new Totals(nutrition, cost);
            total = add(total, sum);
            dayTotals.merge(item.dayIndex(), sum, PlanningService::add);
            conflicts |= !check.eligible();
        }
        var warnings = new ArrayList<String>();
        if (views.stream().anyMatch(ItemView::repeated)) warnings.add("REPEATED_DISHES");
        if (conflicts) warnings.add("RESTRICTION_CONFLICT");
        return new View(plan, List.copyOf(views), dayTotals, total, List.copyOf(warnings), conflicts);
    }

    @Transactional(readOnly = true)
    public DiscoveryService.Page<Plan> list(UUID user, String cursor, int limit) {
        if (limit < 1 || limit > 50) throw new IllegalArgumentException();
        var plans = jdbc.sql("SELECT * FROM meal_plans WHERE user_id=:user ORDER BY created_at DESC,id DESC").param("user", user).query((rs, row) -> mapPlan(rs)).list();
        int start = 0;
        if (cursor != null) {
            UUID after = UUID.fromString(cursor);
            int found = -1;
            for (int n = 0; n < plans.size(); n++) if (plans.get(n).id().equals(after)) found = n;
            if (found < 0) throw new IllegalArgumentException();
            start = found + 1;
        }
        int end = Math.min(start + limit, plans.size());
        return new DiscoveryService.Page<>(plans.subList(start, end), end < plans.size() ? plans.get(end - 1).id().toString() : null, 0, null);
    }

    @Transactional
    public View save(UUID user, UUID id, long expected) {
        lockUser(user);
        var plan = plan(user, id, true);
        revision(plan, expected);
        var view = read(user, id);
        if (view.hasConflicts()) throw conflict();
        if (view.items().size() != plan.daysCount() * 4) throw new IllegalStateException("Incomplete plan");
        for (int day = 1; day <= plan.daysCount(); day++) {
            int d = day;
            if (view.items().stream().filter(i -> i.dayIndex() == d).map(ItemView::mealType).distinct().count() != 4)
                throw new IllegalStateException("Incomplete day");
        }
        if (!plan.state().equals("SAVED")) {
            jdbc.sql("UPDATE meal_plans SET state='SAVED' WHERE id=:id").param("id", id).update();
            bump(id, profiles.get(user).restrictionsRevision());
        }
        return read(user, id);
    }

    @Transactional(readOnly = true)
    public DiscoveryService.Page<DiscoveryService.DishView> alternatives(UUID user, UUID id, UUID itemId, String cursor, int limit) {
        if (limit < 1 || limit > 50) throw new IllegalArgumentException();
        plan(user, id, false);
        var item = item(id, itemId);
        var profile = profiles.get(user);
        var decisions = discovery.decisions(user);
        var recipes = allowed(user, profile, catalog.load(clock.instant())).stream().filter(r -> r.mealTypes().contains(item.mealType()))
                .sorted(Comparator.comparing(r -> r.dishId().toString())).toList();
        if (cursor != null) {
            UUID after = UUID.fromString(cursor);
            recipes = recipes.stream().filter(r -> r.dishId().toString().compareTo(after.toString()) > 0).toList();
        }
        var page = recipes.stream().limit(limit).map(r -> discovery.view(r, profile, decisions, false)).toList();
        return new DiscoveryService.Page<>(page, recipes.size() > limit ? page.getLast().id().toString() : null, profile.restrictionsRevision(), null);
    }

    @Transactional
    public View patch(UUID user, UUID id, UUID itemId, long expected, BigDecimal portion, UUID dish) {
        lockUser(user);
        var plan = plan(user, id, true);
        revision(plan, expected);
        var item = item(id, itemId);
        if ((portion == null) == (dish == null)) throw new IllegalArgumentException();
        var profile = profiles.get(user);
        var world = catalog.load(clock.instant(), Set.of(item.versionId()));
        Recipe recipe;
        List<Ingredient> ingredients;
        if (dish != null) {
            recipe = allowed(user, profile, world).stream().filter(r -> r.dishId().equals(dish) && r.mealTypes().contains(item.mealType())).findFirst().orElseThrow(PlanningService::conflict);
            portion = recipe.defaultPortionGrams();
            ingredients = recipe.pricedIngredients();
        } else {
            recipe = world.versions().get(item.versionId());
            if (!eligibility.evaluateHistorical(recipe.eligibility(), DiscoveryService.restrictions(profile)).eligible())
                throw conflict();
            var prices = snapshots(id).get(itemId);
            var byId = new HashMap<UUID, Snapshot>();
            prices.forEach(s -> byId.put(s.ingredientId(), s));
            ingredients = recipe.ingredients().stream().map(i -> {
                var p = byId.get(i.id());
                return new Ingredient(i.id(), p.name(), i.grams(), p.price100g(), p.priceEffectiveAt(), p.priceSource());
            }).toList();
        }
        var calculated = MealCalculation.snapshot(ingredients, recipe.yieldGrams(), portion);
        jdbc.sql("UPDATE meal_plan_items SET dish_version_id=:version,portion_grams=:portion WHERE id=:id")
                .param("version", recipe.id()).param("portion", portion).param("id", itemId).update();
        jdbc.sql("DELETE FROM plan_item_ingredients WHERE item_id=:id").param("id", itemId).update();
        writeSnapshots(itemId, calculated);
        bump(id, profile.restrictionsRevision());
        return read(user, id);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Shopping shopping(UUID user, UUID id) {
        var view = read(user, id);
        return new Shopping(MealCalculation.shoppingList(view.items().stream().flatMap(i -> i.ingredients().stream()).toList()),
                view.totals().cost(), view.warnings(), view.hasConflicts());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DiscoveryService.DishView recipe(UUID user, UUID id, UUID itemId) {
        plan(user, id, false);
        var item = item(id, itemId);
        var original = catalog.loadHistorical(clock.instant(), Set.of(item.versionId())).versions().get(item.versionId());
        var captured = new HashMap<UUID, Snapshot>();
        snapshots(id).get(itemId).forEach(s -> captured.put(s.ingredientId(), s));
        var components = original.ingredients().stream().map(i -> {
            var s = captured.get(i.id());
            return new Component(i.id(), s.name(), i.grams(), s.price100g(), s.priceEffectiveAt(), s.priceSource(), i.active(), i.reviewed(), i.allergens());
        }).toList();
        var historical = new Recipe(original.id(), original.dishId(), original.state(), original.active(), original.name(), original.description(), original.difficulty(),
                original.cookMinutes(), original.yieldGrams(), original.defaultPortionGrams(), original.nutrition(), original.nutritionBasis(), original.imagePath(), original.imageAlt(), original.mealTypes(), original.tags(), components);
        return discovery.historicalView(historical, profiles.get(user), discovery.decisions(user));
    }

    @Transactional
    public void delete(UUID user, UUID id, long expected) {
        lockUser(user);
        var plan = plan(user, id, true);
        revision(plan, expected);
        jdbc.sql("DELETE FROM meal_plans WHERE id=:id").param("id", id).update();
    }

    private void lockUser(UUID user) {
        jdbc.sql("SELECT id FROM users WHERE id=:id FOR UPDATE").param("id", user).query(UUID.class).optional().orElseThrow(DiscoveryService::notFound);
    }

    private Plan plan(UUID user, UUID id, boolean lock) {
        return jdbc.sql("SELECT * FROM meal_plans WHERE id=:id AND user_id=:user" + (lock ? " FOR UPDATE" : ""))
                .param("id", id).param("user", user).query((rs, row) -> mapPlan(rs)).optional().orElseThrow(DiscoveryService::notFound);
    }

    private Plan mapPlan(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Plan(rs.getObject("id", UUID.class), rs.getObject("start_date", LocalDate.class), rs.getInt("days_count"), rs.getString("state"), rs.getLong("revision"), rs.getLong("restrictions_revision"), rs.getString("algorithm_version"), rs.getLong("seed"));
    }

    private List<Item> items(UUID id) {
        return jdbc.sql("SELECT i.* FROM meal_plan_items i JOIN meal_types m ON m.code=i.meal_type WHERE plan_id=:id ORDER BY day_index,m.sort_order")
                .param("id", id).query((rs, row) -> new Item(rs.getObject("id", UUID.class), rs.getInt("day_index"), MealType.valueOf(rs.getString("meal_type")), rs.getObject("dish_version_id", UUID.class), rs.getBigDecimal("portion_grams"))).list();
    }

    private Item item(UUID plan, UUID item) {
        return items(plan).stream().filter(i -> i.id().equals(item)).findFirst().orElseThrow(DiscoveryService::notFound);
    }

    private Map<UUID, List<Snapshot>> snapshots(UUID plan) {
        // A source may differ between snapshots of the same ingredient after replacement.
        // Rank exact source text, not ingredient IDs or price timestamps, to preserve every captured value.
        var sources = new HashMap<Long, String>();
        var rows = jdbc.sql("""
                SELECT s.*,dense_rank() OVER (ORDER BY s.price_source COLLATE "C") AS source_key
                FROM plan_item_ingredients s JOIN meal_plan_items i ON i.id=s.item_id
                WHERE i.plan_id=:id ORDER BY s.ingredient_id
                """).param("id", plan).query((rs, row) -> {
            long key = rs.getLong("source_key");
            var source = sources.get(key);
            if (source == null) {
                source = rs.getString("price_source");
                sources.put(key, source);
            }
            return Map.entry(rs.getObject("item_id", UUID.class), new Snapshot(rs.getObject("ingredient_id", UUID.class), rs.getString("ingredient_name"),
                    rs.getBigDecimal("required_grams"), rs.getBigDecimal("price_100g"), rs.getTimestamp("price_effective_at").toInstant(), source));
        }).list();
        var grouped = new HashMap<UUID, List<Snapshot>>();
        rows.forEach(e -> grouped.computeIfAbsent(e.getKey(), ignored -> new ArrayList<>()).add(e.getValue()));
        return grouped;
    }

    private void writeSnapshots(UUID item, List<Snapshot> rows) {
        batchJdbc.batchUpdate("INSERT INTO plan_item_ingredients VALUES (?,?,?,?,?,?,?)", rows, 64, (ps, s) -> {
            ps.setObject(1, item);
            ps.setObject(2, s.ingredientId());
            ps.setString(3, s.name());
            ps.setBigDecimal(4, s.requiredGrams());
            ps.setBigDecimal(5, s.price100g());
            ps.setTimestamp(6, Timestamp.from(s.priceEffectiveAt()));
            ps.setString(7, s.priceSource());
        });
    }

    private void bump(UUID plan, long restrictions) {
        jdbc.sql("UPDATE meal_plans SET revision=revision+1,restrictions_revision=:restrictions,updated_at=now() WHERE id=:id").param("restrictions", restrictions).param("id", plan).update();
    }

    public record Plan(UUID id, LocalDate startDate, int daysCount, String state, long revision,
                       long restrictionsRevision, String algorithmVersion, long seed) {
    }

    private record Item(UUID id, int dayIndex, MealType mealType, UUID versionId, BigDecimal portionGrams) {
    }

    public record ItemView(UUID id, int dayIndex, MealType mealType, UUID dishId, UUID versionId, String name,
                           String imagePath,
                           BigDecimal portionGrams, Nutrition nutrition100g, Nutrition nutrition, BigDecimal cost,
                           List<Snapshot> ingredients, boolean repeated, Set<EligibilityService.Reason> conflicts) {
    }

    public record Totals(Nutrition nutrition, BigDecimal cost) {
    }

    public record View(Plan plan, List<ItemView> items, Map<Integer, Totals> dayTotals, Totals totals,
                       List<String> warnings, boolean hasConflicts) {
    }

    public record Readiness(Map<MealType, Integer> candidateCounts, List<MealType> missingMealTypes,
                            boolean canGenerate) {
    }

    public record Generated(View view, boolean reused) {
    }

    public record Shopping(List<ShoppingItem> items, BigDecimal totalCost, List<String> warnings,
                           boolean hasConflicts) {
    }
}
