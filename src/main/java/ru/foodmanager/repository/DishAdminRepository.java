package ru.foodmanager.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import ru.foodmanager.dto.CatalogDocument;
import ru.foodmanager.dto.DishDraftRequest;
import ru.foodmanager.dto.DishVersionView;
import ru.foodmanager.model.DishEntity;
import ru.foodmanager.model.DishVersionEntity;
import ru.foodmanager.model.MealType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Repository
public class DishAdminRepository {
    private final JdbcClient jdbc;
    private final DishVersionJpaRepository entities;
    private final DishJpaRepository dishes;
    private final EntityManager entityManager;

    DishAdminRepository(JdbcClient jdbc, DishVersionJpaRepository entities, DishJpaRepository dishes,
                        EntityManager entityManager) {
        this.jdbc = jdbc;
        this.entities = entities;
        this.dishes = dishes;
        this.entityManager = entityManager;
    }

    public Optional<Dish> findDish(UUID id) {
        return dishes.findById(id).map(DishAdminRepository::dishView);
    }

    public List<CoverageRow> coverage() {
        return jdbc.sql("""
                SELECT d.primary_feed_type, v.difficulty, v.cook_minutes,
                       CASE WHEN groups.quantity=1 THEN groups.code END AS group_code,
                       CASE WHEN groups.quantity=1 THEN groups.name END AS group_name
                FROM dishes d JOIN dish_versions v ON v.dish_id=d.id
                CROSS JOIN LATERAL (
                    SELECT count(*) AS quantity, min(t.code) AS code, min(t.name) AS name
                    FROM dish_tags dt JOIN tags t ON t.id=dt.tag_id
                    WHERE dt.dish_version_id=v.id AND t.category=:groupCategory
                ) groups
                WHERE d.active AND v.state='PUBLISHED'
                """).param("groupCategory", CatalogDocument.CATALOG_GROUP).query(CoverageRow.class).list();
    }

    public List<ListEntry> search(String query, long offset, int limit) {
        return jdbc.sql("""
                SELECT d.id, d.code, v.name, d.active, v.state
                FROM dishes d
                JOIN LATERAL (
                    SELECT name,state FROM dish_versions WHERE dish_id=d.id
                    ORDER BY (state='PUBLISHED') DESC, version_no DESC LIMIT 1
                ) v ON true
                WHERE position(lower(:q) in lower(d.code))>0 OR position(lower(:q) in lower(v.name))>0
                ORDER BY lower(v.name), d.id OFFSET :offset LIMIT :limit
                """).param("q", query).param("offset", offset).param("limit", limit).query(ListEntry.class).list();
    }

    public List<DishVersionView> versions(UUID dishId) {
        return jdbc.sql("""
                SELECT id, version_no, name, state, lock_version
                FROM dish_versions WHERE dish_id=:dish ORDER BY version_no DESC
                """).param("dish", dishId).query(DishVersionView.class).list();
    }

    public Optional<RecipeVersion> recipe(UUID dishId, UUID id) {
        var meals = jdbc.sql("SELECT meal_type FROM dish_meal_types WHERE dish_version_id=:id")
                .param("id", id).query(String.class).list().stream().map(MealType::valueOf).toList();
        var ingredients = jdbc.sql("SELECT ingredient_id, grams FROM dish_ingredients WHERE dish_version_id=:id ORDER BY ingredient_id")
                .param("id", id).query(DishDraftRequest.Amount.class).list();
        var steps = jdbc.sql("SELECT instruction FROM recipe_steps WHERE dish_version_id=:id ORDER BY step_no")
                .param("id", id).query(String.class).list();
        var tags = jdbc.sql("SELECT tag_id FROM dish_tags WHERE dish_version_id=:id")
                .param("id", id).query(UUID.class).list();
        return jdbc.sql("""
                SELECT v.*, coalesce(v.draft_primary_feed_type, d.primary_feed_type) AS recipe_primary
                FROM dish_versions v JOIN dishes d ON d.id=v.dish_id
                WHERE v.dish_id=:dish AND v.id=:id
                """).param("dish", dishId).param("id", id).query((rs, row) -> {
            String primary = rs.getString("recipe_primary");
            MealType primaryType = primary == null ? null : MealType.valueOf(primary);
            if (!meals.contains(primaryType) && meals.size() == 1) primaryType = meals.getFirst();
            var recipe = new DishDraftRequest(rs.getString("name"), rs.getString("description"),
                    rs.getInt("difficulty"), rs.getInt("cook_minutes"), rs.getBigDecimal("yield_grams"),
                    rs.getBigDecimal("default_portion_grams"), rs.getBigDecimal("kcal_100g"), rs.getBigDecimal("protein_100g"),
                    rs.getBigDecimal("fat_100g"), rs.getBigDecimal("carbs_100g"), rs.getString("nutrition_basis"),
                    rs.getString("image_path"), rs.getString("image_alt"), rs.getString("image_source"),
                    rs.getString("image_license"), Set.copyOf(meals), primaryType, ingredients, steps, Set.copyOf(tags));
            return new RecipeVersion(new DishVersionView(id, rs.getInt("version_no"), recipe.name(),
                    rs.getString("state"), rs.getLong("lock_version")), recipe);
        }).optional();
    }

    public List<Choice> ingredientChoices() {
        return jdbc.sql("SELECT id,name FROM ingredients WHERE active ORDER BY name,id").query(Choice.class).list();
    }

    public List<Choice> tagChoices() {
        return tagChoices(false);
    }

    public List<Choice> groupChoices() {
        return tagChoices(true);
    }

    private List<Choice> tagChoices(boolean groups) {
        return jdbc.sql("SELECT id,name FROM tags WHERE (category=:category)=:groups ORDER BY name,id")
                .param("category", CatalogDocument.CATALOG_GROUP).param("groups", groups).query(Choice.class).list();
    }

    public Optional<DishVersionView> lockVersion(UUID dishId, UUID id) {
        lockDish(dishId);
        return jdbc.sql("""
                SELECT id, version_no, name, state, lock_version
                FROM dish_versions WHERE dish_id=:dish AND id=:id FOR UPDATE
                """).param("dish", dishId).param("id", id).query(DishVersionView.class).optional();
    }

    public Optional<DishEntity> lockDish(UUID id) {
        return dishes.lockById(id);
    }

    public boolean createDish(UUID id, String code) {
        if (dishes.existsByCode(code)) return false;
        entityManager.persist(new DishEntity(id, code));
        dishes.flush();
        return true;
    }

    public DishVersionView createDraft(UUID dishId, DishDraftRequest recipe) {
        int number = jdbc.sql("SELECT coalesce(max(version_no),0)+1 FROM dish_versions WHERE dish_id=:id")
                .param("id", dishId).query(Integer.class).single();
        UUID id = UUID.randomUUID();
        var version = entities.saveAndFlush(new DishVersionEntity(id, dishId, number, draftFields(recipe)));
        return versionView(version);
    }

    public DishVersionView replaceDraft(UUID id, DishDraftRequest recipe) {
        var version = entities.findById(id).orElseThrow();
        long previousRevision = version.revision();
        version.replace(draftFields(recipe));
        entities.flush();
        // Replacing only ingredients or steps still invalidates the editor's previous revision.
        if (version.revision() == previousRevision)
            entityManager.lock(version, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
        return versionView(version);
    }

    public int countActiveIngredients(List<UUID> ids) {
        return jdbc.sql("SELECT count(*) FROM ingredients WHERE active AND id IN (:ids)")
                .param("ids", ids).query(Integer.class).single();
    }

    public int countKnownTags(Set<UUID> ids) {
        return jdbc.sql("SELECT count(*) FROM tags WHERE id IN (:ids)")
                .param("ids", ids).query(Integer.class).single();
    }

    public void deleteDraft(UUID id) {
        entities.deleteById(id);
        entities.flush();
    }

    public Publication publication(UUID id) {
        return jdbc.sql("""
                SELECT v.draft_primary_feed_type AS primary_feed_type, v.image_path,
                       (SELECT count(*) FROM dish_tags dt JOIN tags t ON t.id=dt.tag_id
                           WHERE dt.dish_version_id=v.id AND t.category=:category) AS group_count,
                       EXISTS (SELECT 1 FROM dish_ingredients di WHERE di.dish_version_id=v.id
                           AND round(di.grams*v.default_portion_grams/v.yield_grams, 3)=0) AS zero_portion_mass
                FROM dish_versions v WHERE v.id=:id
                """).param("id", id).param("category", CatalogDocument.CATALOG_GROUP).query(Publication.class).single();
    }

    public Optional<DishVersionView> publish(UUID dishId, UUID versionId, String primaryFeedType) {
        entities.retirePublished(dishId);
        dishes.findById(dishId).orElseThrow().activate(primaryFeedType);
        dishes.flush();
        if (entities.publish(versionId, Instant.now()) != 1) return Optional.empty();
        return entities.findById(versionId).map(DishAdminRepository::versionView);
    }

    public void archive(UUID dishId) {
        entities.retirePublished(dishId);
        dishes.findById(dishId).orElseThrow().deactivate();
    }

    public record Dish(UUID id, String code, boolean active, String primaryFeedType) {}

    public record CoverageRow(String primaryFeedType, int difficulty, int cookMinutes, String groupCode, String groupName) {}

    public record ListEntry(UUID id, String code, String name, boolean active, String state) {}


    public record Publication(String primaryFeedType, String imagePath, int groupCount, boolean zeroPortionMass) {}

    public record RecipeVersion(DishVersionView version, DishDraftRequest recipe) {}

    public record Choice(UUID id, String name) {}

    private static Dish dishView(DishEntity entity) {
        return new Dish(entity.id(), entity.code(), entity.active(), entity.primaryFeedType());
    }

    private static DishVersionView versionView(DishVersionEntity entity) {
        return new DishVersionView(entity.id(), entity.versionNo(), entity.name(), entity.state(), entity.revision());
    }

    private static DishVersionEntity.Draft draftFields(DishDraftRequest recipe) {
        var amounts = new java.util.LinkedHashMap<UUID, BigDecimal>();
        recipe.ingredients().forEach(amount -> amounts.put(amount.ingredientId(), amount.grams()));
        return new DishVersionEntity.Draft(recipe.name(), recipe.description(), recipe.difficulty().shortValue(),
                recipe.cookMinutes(), recipe.yieldGrams(), recipe.portionGrams(), recipe.kcal(), recipe.protein(),
                recipe.fat(), recipe.carbs(), recipe.nutritionBasis(), recipe.imagePath(), recipe.imageAlt(),
                recipe.imageSource(), recipe.imageLicense(), recipe.mealTypes(), recipe.primaryFeedType(),
                amounts, recipe.steps(), recipe.tagIds());
    }
}
