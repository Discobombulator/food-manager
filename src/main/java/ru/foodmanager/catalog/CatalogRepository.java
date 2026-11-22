package ru.foodmanager.catalog;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import ru.foodmanager.calculation.MealCalculation;
import ru.foodmanager.discovery.EligibilityService;
import ru.foodmanager.planning.PlanGenerator.MealType;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

/**
 * Loads immutable recipe versions, live allergen metadata and one price timestamp in one SQL snapshot.
 */
@Repository
public class CatalogRepository {
    void lockForPublication() {
        jdbc.sql("SELECT pg_advisory_xact_lock(7264319)").query((rs, row) -> 0).single();
    }

    void incrementRevision() {
        jdbc.sql("UPDATE catalog_state SET catalog_revision=catalog_revision+1 WHERE id=1").update();
    }

    public Summary summary() {
        return jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM catalog_imports WHERE demonstration) AS demonstration,
                       (SELECT count(*) FROM dishes d JOIN dish_versions v ON v.dish_id=d.id
                        WHERE d.active AND v.state='PUBLISHED') AS size
                """).query(Summary.class).single();
    }

    public record Summary(boolean demonstration, int size) {}
    // V2 forbids changes to published/retired recipe content. Mutable publication status,
    // dish activity, prices and ingredient/allergen metadata are never stored here.
    private final Map<UUID, Header> headers = new LinkedHashMap<>();
    private final JdbcClient jdbc;

    public CatalogRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static Header readHeader(ResultSet rs, boolean light) throws SQLException {
        var meals = EnumSet.noneOf(MealType.class);
        for (Object value : (Object[]) rs.getArray("meals").getArray()) meals.add(MealType.valueOf(value.toString()));
        return new Header(light ? null : rs.getString("name"), light ? null : rs.getString("description"), rs.getInt("difficulty"), rs.getInt("cook_minutes"),
                rs.getBigDecimal("yield_grams"), rs.getBigDecimal("default_portion_grams"),
                new MealCalculation.Nutrition(rs.getBigDecimal("kcal_100g"), rs.getBigDecimal("protein_100g"), rs.getBigDecimal("fat_100g"), rs.getBigDecimal("carbs_100g")),
                light ? null : rs.getString("nutrition_basis"), light ? null : rs.getString("image_path"), light ? null : rs.getString("image_alt"),
                Set.copyOf(meals), uuidSet(rs.getArray("tags")));
    }

    private static Set<UUID> uuidSet(java.sql.Array array) throws java.sql.SQLException {
        var result = new HashSet<UUID>();
        for (Object id : (Object[]) array.getArray()) result.add(UUID.fromString(id.toString()));
        return Set.copyOf(result);
    }

    private synchronized Header header(UUID version, ResultSet rs) throws SQLException {
        if (rs.getString("state").equals("DRAFT")) return readHeader(rs, false);
        var header = headers.get(version);
        if (header == null) {
            header = readHeader(rs, false);
            headers.put(version, header);
            if (headers.size() > 2048) headers.remove(headers.keySet().iterator().next());
        }
        return header;
    }

    public World load(Instant at) {
        return load(at, Set.of());
    }

    public World load(Instant at, Set<UUID> historicalVersions) {
        return load(at, historicalVersions, true, false);
    }

    /**
     * Eligibility/ranking projection only; hydrate selected versions before returning cards.
     */
    public World loadForSelection(Instant at) {
        return load(at, Set.of(), true, true);
    }

    /**
     * Saved menus need exact recipe versions and live ingredient restrictions.
     */
    public World loadHistorical(Instant at, Set<UUID> historicalVersions) {
        return load(at, historicalVersions, false, false);
    }

    private World load(Instant at, Set<UUID> historicalVersions, boolean includeCurrent, boolean selectionOnly) {
        // Retain the actual immutable values for the whole query, even if another
        // request evicts an entry while PostgreSQL omits its already-known text.
        Map<UUID, Header> reusable;
        synchronized (this) {
            reusable = selectionOnly ? Map.of() : Map.copyOf(headers);
        }
        var grouped = new LinkedHashMap<UUID, Recipe>();
        // Metadata is identical for an ingredient within this SQL snapshot. Decode its
        // UTF-8 price provenance once, while retaining each recipe's distinct quantity.
        var ingredients = new HashMap<UUID, Component>();
        jdbc.sql("""
                WITH selected_versions AS MATERIALIZED (
                  SELECT v.*,d.active AS dish_active FROM dish_versions v JOIN dishes d ON d.id=v.dish_id
                  WHERE v.id = ANY(:historical) OR (:includeCurrent AND (v.state='PUBLISHED' OR (v.state='RETIRED' AND NOT EXISTS (
                    SELECT 1 FROM dish_versions newer WHERE newer.dish_id=v.dish_id AND newer.version_no>v.version_no AND newer.state<>'DRAFT'
                  ))))
                ), meal_data AS (
                  SELECT m.dish_version_id,array_agg(m.meal_type ORDER BY m.meal_type) AS meals
                  FROM dish_meal_types m JOIN selected_versions v ON v.id=m.dish_version_id GROUP BY m.dish_version_id
                ), tag_data AS (
                  SELECT t.dish_version_id,array_agg(t.tag_id) AS tags
                  FROM dish_tags t JOIN selected_versions v ON v.id=t.dish_version_id GROUP BY t.dish_version_id
                ), allergen_data AS (
                  SELECT ingredient_id,array_agg(allergen_id) AS allergens FROM ingredient_allergens GROUP BY ingredient_id
                ), ingredient_data AS MATERIALIZED (
                  SELECT i.*,p.price_100g,p.effective_at,p.source AS price_source,COALESCE(a.allergens,ARRAY[]::uuid[]) AS allergens
                  FROM ingredients i LEFT JOIN allergen_data a ON a.ingredient_id=i.id
                  LEFT JOIN LATERAL (SELECT price_100g,effective_at,source FROM ingredient_prices
                    WHERE ingredient_id=i.id AND effective_at <= :at ORDER BY effective_at DESC LIMIT 1) p ON true
                  WHERE i.id IN (SELECT di.ingredient_id FROM dish_ingredients di JOIN selected_versions v ON v.id=di.dish_version_id)
                )
                SELECT v.id,v.dish_id,v.state,v.dish_active,v.difficulty,v.cook_minutes,
                       v.yield_grams,v.default_portion_grams,v.kcal_100g,v.protein_100g,v.fat_100g,v.carbs_100g,
                       CASE WHEN :selectionOnly OR v.id=ANY(:cachedHeaders) THEN NULL ELSE v.name END AS name,
                       CASE WHEN :selectionOnly OR v.id=ANY(:cachedHeaders) THEN NULL ELSE v.description END AS description,
                       CASE WHEN :selectionOnly OR v.id=ANY(:cachedHeaders) THEN NULL ELSE v.nutrition_basis END AS nutrition_basis,
                       CASE WHEN :selectionOnly OR v.id=ANY(:cachedHeaders) THEN NULL ELSE v.image_path END AS image_path,
                       CASE WHEN :selectionOnly OR v.id=ANY(:cachedHeaders) THEN NULL ELSE v.image_alt END AS image_alt,
                       di.ingredient_id,di.grams,
                       CASE WHEN :selectionOnly THEN NULL ELSE i.name END AS ingredient_name,
                       i.active AS ingredient_active,i.allergen_reviewed,i.price_100g,i.effective_at,
                       CASE WHEN :selectionOnly THEN NULL ELSE i.price_source END AS price_source,
                       COALESCE(m.meals,ARRAY[]::varchar[]) AS meals,
                       COALESCE(t.tags,ARRAY[]::uuid[]) AS tags,
                       i.allergens
                FROM selected_versions v
                LEFT JOIN dish_ingredients di ON di.dish_version_id=v.id
                LEFT JOIN ingredient_data i ON i.id=di.ingredient_id
                LEFT JOIN meal_data m ON m.dish_version_id=v.id
                LEFT JOIN tag_data t ON t.dish_version_id=v.id
                ORDER BY v.id,i.id
                """).param("cachedHeaders", reusable.keySet().toArray(UUID[]::new)).param("selectionOnly", selectionOnly).param("includeCurrent", includeCurrent).param("at", Timestamp.from(at)).param("historical", historicalVersions.toArray(UUID[]::new)).query(rs -> {
            while (rs.next()) {
                UUID version = rs.getObject("id", UUID.class);
                Recipe recipe = grouped.get(version);
                if (recipe == null) {
                    var h = selectionOnly ? readHeader(rs, true) : reusable.get(version);
                    if (h == null) h = header(version, rs);
                    recipe = new Recipe(version, rs.getObject("dish_id", UUID.class), rs.getString("state"), rs.getBoolean("dish_active"),
                            h.name(), h.description(), h.difficulty(), h.cookMinutes(), h.yieldGrams(), h.portion(), h.nutrition(),
                            h.basis(), h.image(), h.alt(), h.meals(), h.tags(), new ArrayList<>());
                    grouped.put(version, recipe);
                }
                UUID ingredient = rs.getObject("ingredient_id", UUID.class);
                if (ingredient != null) {
                    var metadata = ingredients.get(ingredient);
                    if (metadata == null) {
                        metadata = new Component(ingredient, selectionOnly ? null : rs.getString("ingredient_name"), rs.getBigDecimal("grams"),
                                rs.getBigDecimal("price_100g"), rs.getTimestamp("effective_at") == null ? null : rs.getTimestamp("effective_at").toInstant(),
                                selectionOnly ? null : rs.getString("price_source"), rs.getBoolean("ingredient_active"), rs.getBoolean("allergen_reviewed"), uuidSet(rs.getArray("allergens")));
                        ingredients.put(ingredient, metadata);
                    }
                    recipe.ingredients().add(new Component(ingredient, metadata.name(), rs.getBigDecimal("grams"), metadata.price100g(),
                            metadata.priceDate(), metadata.priceSource(), metadata.active(), metadata.reviewed(), metadata.allergens()));
                }
            }
            return grouped;
        });
        var current = new HashMap<UUID, Recipe>();
        grouped.values().stream().filter(r -> r.state().equals("PUBLISHED")).forEach(r -> current.put(r.dishId(), r));
        // Keep the last retired version visible in personal history when there is no current publication.
        return new World(Collections.unmodifiableMap(grouped), Collections.unmodifiableMap(current));
    }

    public List<String> steps(UUID version) {
        return jdbc.sql("SELECT instruction FROM recipe_steps WHERE dish_version_id=:id ORDER BY step_no").param("id", version).query(String.class).list();
    }

    public record Component(UUID id, String name, BigDecimal grams, BigDecimal price100g, Instant priceDate,
                            String priceSource, boolean active, boolean reviewed, Set<UUID> allergens) {
        public MealCalculation.Ingredient priced() {
            return new MealCalculation.Ingredient(id, name, grams, price100g, priceDate, priceSource);
        }

        EligibilityService.Ingredient eligibility() {
            return new EligibilityService.Ingredient(id, active, reviewed, price100g != null, allergens);
        }
    }

    public record Recipe(UUID id, UUID dishId, String state, boolean active, String name, String description,
                         int difficulty, int cookMinutes, BigDecimal yieldGrams, BigDecimal defaultPortionGrams,
                         MealCalculation.Nutrition nutrition, String nutritionBasis, String imagePath, String imageAlt,
                         Set<MealType> mealTypes, Set<UUID> tags, List<Component> ingredients) {
        public EligibilityService.Dish eligibility() {
            return new EligibilityService.Dish(dishId, active, state.equals("PUBLISHED"), ingredients.stream().map(Component::eligibility).toList());
        }

        public List<MealCalculation.Ingredient> pricedIngredients() {
            return ingredients.stream().map(Component::priced).toList();
        }
    }

    public record World(Map<UUID, Recipe> versions, Map<UUID, Recipe> current) {
    }

    private record Header(String name, String description, int difficulty, int cookMinutes, BigDecimal yieldGrams,
                          BigDecimal portion, MealCalculation.Nutrition nutrition, String basis, String image,
                          String alt,
                          Set<MealType> meals, Set<UUID> tags) {
    }
}
