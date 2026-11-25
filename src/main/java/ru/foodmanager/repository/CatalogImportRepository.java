package ru.foodmanager.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import ru.foodmanager.dto.CatalogDocument.Dish;
import ru.foodmanager.dto.CatalogDocument.Product;
import ru.foodmanager.dto.CatalogDocument.Tag;
import ru.foodmanager.model.MealType;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

@Repository
public class CatalogImportRepository {
    private final JdbcClient jdbc;

    CatalogImportRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void writeIngredient(Product i) {
        UUID id = catalogId("ingredient", i.code());
        jdbc.sql("""
                INSERT INTO ingredients(id,code,name,kcal_100g,protein_100g,fat_100g,carbs_100g,nutrition_source,allergen_reviewed)
                VALUES (:id,:code,:name,:k,:p,:f,:c,:source,true)
                ON CONFLICT(code) DO UPDATE SET name=excluded.name,kcal_100g=excluded.kcal_100g,protein_100g=excluded.protein_100g,
                fat_100g=excluded.fat_100g,carbs_100g=excluded.carbs_100g,nutrition_source=excluded.nutrition_source,allergen_reviewed=true,updated_at=now()
                """).param("id", id).param("code", i.code()).param("name", i.name()).param("k", i.kcal()).param("p", i.protein()).param("f", i.fat()).param("c", i.carbs()).param("source", i.source()).update();
        id = jdbc.sql("SELECT id FROM ingredients WHERE code=:code").param("code", i.code()).query(UUID.class).single();
        jdbc.sql("DELETE FROM ingredient_allergens WHERE ingredient_id=:id").param("id", id).update();
        for (var a : i.allergens().entrySet())
            jdbc.sql("INSERT INTO ingredient_allergens SELECT :id,id,:p FROM allergens WHERE code=:code")
                    .param("id", id).param("p", a.getValue()).param("code", a.getKey()).update();
        // A historical price is immutable: conflicting same-date values are an import error.
        var existing = jdbc.sql("SELECT price_100g FROM ingredient_prices WHERE ingredient_id=:id AND effective_at=:at")
                .param("id", id).param("at", Timestamp.from(i.priceEffectiveAt())).query(BigDecimal.class).optional();
        if (existing.isPresent() && existing.get().compareTo(i.price100g()) != 0)
            throw new IllegalArgumentException("Price date already has another value: " + i.code());
        jdbc.sql("INSERT INTO ingredient_prices(id,ingredient_id,price_100g,currency,effective_at,source) VALUES (:price,:id,:value,'RUB',:at,:source) ON CONFLICT(ingredient_id,effective_at) DO NOTHING")
                .param("price", UUID.randomUUID()).param("id", id).param("value", i.price100g()).param("at", Timestamp.from(i.priceEffectiveAt())).param("source", i.priceSource()).update();
    }


    public DishIdentity lockDish(Dish d) {
        jdbc.sql("INSERT INTO dishes(id,code) VALUES (:id,:code) ON CONFLICT(code) DO NOTHING").param("id", catalogId("dish", d.code())).param("code", d.code()).update();
        return jdbc.sql("SELECT id,primary_feed_type FROM dishes WHERE code=:code FOR UPDATE")
                .param("code", d.code())
                .query((rs, row) -> {
                    String type = rs.getString("primary_feed_type");
                    return new DishIdentity(rs.getObject("id", UUID.class), type == null ? null : MealType.valueOf(type));
                }).single();

    }

    public void activate(UUID dish, MealType primary) {
        jdbc.sql("UPDATE dishes SET active=true, primary_feed_type=:type WHERE id=:id")
                .param("id", dish).param("type", primary.name()).update();

    }

    public void publishVersion(UUID dish, Dish d, String basis) {
        if (jdbc.sql("SELECT EXISTS(SELECT 1 FROM dish_versions WHERE dish_id=:id AND state='PUBLISHED' AND nutrition_basis=:basis)")
                .param("id", dish).param("basis", basis).query(Boolean.class).single()) return;
        int number = jdbc.sql("SELECT coalesce(max(version_no),0)+1 FROM dish_versions WHERE dish_id=:id").param("id", dish).query(Integer.class).single();
        UUID version = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO dish_versions(id,dish_id,version_no,name,description,difficulty,cook_minutes,yield_grams,default_portion_grams,
                        kcal_100g,protein_100g,fat_100g,carbs_100g,nutrition_basis,image_path,image_alt,image_source,image_license)
                        VALUES (:id,:dish,:version,:name,:description,:difficulty,:minutes,:yield,:portion,:k,:p,:f,:c,:basis,:image,:alt,:source,:license)
                        """).param("id", version).param("dish", dish).param("version", number).param("name", d.name()).param("description", d.description())
                .param("difficulty", d.difficulty()).param("minutes", d.cookMinutes()).param("yield", d.yieldGrams()).param("portion", d.portionGrams())
                .param("k", d.kcal()).param("p", d.protein()).param("f", d.fat()).param("c", d.carbs()).param("basis", basis)
                .param("image", d.imagePath()).param("alt", d.imageAlt()).param("source", d.imageSource()).param("license", d.imageLicense()).update();
        for (var i : d.ingredients())
            jdbc.sql("INSERT INTO dish_ingredients SELECT :version,id,:grams FROM ingredients WHERE code=:code")
                    .param("version", version).param("grams", i.grams()).param("code", i.ingredient()).update();
        for (int n = 0; n < d.steps().size(); n++)
            jdbc.sql("INSERT INTO recipe_steps VALUES (:id,:n,:text)").param("id", version).param("n", n + 1).param("text", d.steps().get(n)).update();
        for (var meal : d.mealTypes())
            jdbc.sql("INSERT INTO dish_meal_types VALUES (:id,:meal)").param("id", version).param("meal", meal.name()).update();
        if (d.tags() != null) for (var tag : d.tags())
            jdbc.sql("INSERT INTO dish_tags SELECT :id,id FROM tags WHERE code=:code").param("id", version).param("code", tag).update();
        jdbc.sql("UPDATE dish_versions SET state='RETIRED' WHERE dish_id=:id AND state='PUBLISHED'").param("id", dish).update();
        jdbc.sql("UPDATE dish_versions SET state='PUBLISHED',published_at=now() WHERE id=:id").param("id", version).update();
    }

    public record DishIdentity(UUID id, MealType primaryFeedType) {}
    public boolean initialized() {
        return jdbc.sql("SELECT EXISTS(SELECT 1 FROM dishes) OR EXISTS(SELECT 1 FROM catalog_imports)").query(Boolean.class).single();
    }

    public Map<String, MealType> primaryTypes() {
        var types = new HashMap<String, MealType>();
        jdbc.sql("SELECT code,primary_feed_type FROM dishes WHERE primary_feed_type IS NOT NULL")
                .query((rs, row) -> Map.entry(rs.getString(1), MealType.valueOf(rs.getString(2))))
                .list().forEach(entry -> types.put(entry.getKey(), entry.getValue()));
        return types;
    }

    public Set<String> allergenCodes() {
        return new HashSet<>(jdbc.sql("SELECT code FROM allergens").query(String.class).list());
    }

    public Map<String, String> tagCategories() {
        return jdbc.sql("SELECT code, category FROM tags")
                .query((rs, row) -> Map.entry(rs.getString(1), rs.getString(2)))
                .list().stream().collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    public Optional<BigDecimal> price(String code, Instant at) {
        return jdbc.sql("SELECT p.price_100g FROM ingredient_prices p JOIN ingredients i ON i.id=p.ingredient_id WHERE i.code=:code AND p.effective_at=:at")
                .param("code", code).param("at", Timestamp.from(at)).query(BigDecimal.class).optional();
    }

    public boolean imported(String hash) {
        return jdbc.sql("SELECT EXISTS(SELECT 1 FROM catalog_imports WHERE content_hash=:hash)").param("hash", hash).query(Boolean.class).single();
    }

    public void writeTag(Tag tag) {
        jdbc.sql("INSERT INTO tags(id,code,name,category) VALUES (:id,:code,:name,:category) ON CONFLICT(code) DO UPDATE SET name=excluded.name,category=excluded.category")
                .param("id", catalogId("tag", tag.code())).param("code", tag.code()).param("name", tag.name()).param("category", tag.category()).update();
    }

    public void deactivateExcept(List<String> codes) {
        jdbc.sql("UPDATE dishes SET active=false WHERE code NOT IN (:codes)").param("codes", codes).update();
    }

    public void recordImport(String hash, boolean demonstration) {
        jdbc.sql("INSERT INTO catalog_imports(content_hash,demonstration) VALUES (:h,:d)").param("h", hash).param("d", demonstration).update();
    }

    private static UUID catalogId(String type, String code) {
        return UUID.nameUUIDFromBytes((type + ":" + code).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
