package ru.foodmanager.catalog;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ResourceLoader;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.foodmanager.planning.PlanGenerator.MealType;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

/**
 * Catalog import with shared validation for preview and publication.
 */
@Service
public class CatalogImportService {
    static final int MAX_FILE_BYTES = 5_000_000;
    static final String CATALOG_GROUP = "CATALOG_GROUP";
    private final ObjectMapper json;
    private final JdbcClient jdbc;
    private final ResourceLoader resources;
    private final CatalogRepository catalog;

    public CatalogImportService(ObjectMapper json, JdbcClient jdbc, ResourceLoader resources, CatalogRepository catalog) {
        this.json = json;
        this.jdbc = jdbc;
        this.resources = resources;
        this.catalog = catalog;
    }

    private static UUID id(String type, String code) {
        return UUID.nameUUIDFromBytes((type + ":" + code).getBytes(StandardCharsets.UTF_8));
    }

    private static void code(String v, String p, List<String> e) {
        if (v == null || !v.matches("[a-z0-9_]{1,64}")) e.add(p + ": неверный код");
    }

    private static void text(String v, int max, String p, List<String> e) {
        if (v == null || v.isBlank() || v.length() > max) e.add(p + ": обязательное поле, максимум " + max);
    }

    private static void number(BigDecimal v, BigDecimal min, BigDecimal max, int scale, String p, List<String> e) {
        if (v == null || v.compareTo(min) < 0 || v.compareTo(max) > 0 || v.stripTrailingZeros().scale() > scale)
            e.add(p + ": неверный диапазон или точность");
    }

    private static void nutrition(BigDecimal k, BigDecimal p, BigDecimal f, BigDecimal c, String path, List<String> e) {
        number(k, BigDecimal.ZERO, new BigDecimal("99999999"), 4, path + ".kcal", e);
        number(p, BigDecimal.ZERO, new BigDecimal("100"), 4, path + ".protein", e);
        number(f, BigDecimal.ZERO, new BigDecimal("100"), 4, path + ".fat", e);
        number(c, BigDecimal.ZERO, new BigDecimal("100"), 4, path + ".carbs", e);
    }

    @Transactional(rollbackFor = Exception.class)
    public Report run(byte[] bytes, boolean dryRun, boolean allowDemo) throws Exception {
        if (!dryRun) catalog.lockForPublication();
        return importCatalog(bytes, dryRun, allowDemo);
    }

    @Transactional(rollbackFor = Exception.class)
    public Optional<Report> seedIfEmpty(byte[] bytes) throws Exception {
        catalog.lockForPublication();
        boolean initialized = jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM dishes) OR EXISTS(SELECT 1 FROM catalog_imports)
                """).query(Boolean.class).single();
        return initialized ? Optional.empty() : Optional.of(importCatalog(bytes, false, true));
    }

    private Report importCatalog(byte[] bytes, boolean dryRun, boolean allowDemo) throws Exception {
        if (bytes.length > MAX_FILE_BYTES) throw new IllegalArgumentException("Catalog file exceeds 5 MB");
        Document doc;
        try {
            doc = json.readValue(bytes, Document.class);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return new Report(false, dryRun, false, 0, 0, List.of("JSON: " + e.getOriginalMessage()));
        }
        if (doc == null) return new Report(false, dryRun, false, 0, 0, List.of("JSON: требуется объект каталога"));
        var errors = new ArrayList<String>();
        if (doc.schemaVersion() != 1 && doc.schemaVersion() != 2)
            errors.add("schemaVersion: ожидается 1 или 2");
        if (doc.demonstration() && !allowDemo) errors.add("demonstration: тестовый каталог разрешён только явно");
        var currentTypes = new HashMap<String, MealType>();
        jdbc.sql("SELECT code,primary_feed_type FROM dishes WHERE primary_feed_type IS NOT NULL")
                .query((rs, row) -> Map.entry(rs.getString(1), MealType.valueOf(rs.getString(2))))
                .list().forEach(entry -> currentTypes.put(entry.getKey(), entry.getValue()));
        var knownAllergens = new HashSet<>(jdbc.sql("SELECT code FROM allergens").query(String.class).list());
        var products = new HashMap<String, Product>();
        var codes = new HashSet<String>();
        var tagCodes = new HashSet<String>();
        var catalogGroups = new HashSet<String>();
        var existingTagCategories = jdbc.sql("SELECT code, category FROM tags")
                .query((rs, row) -> Map.entry(rs.getString(1), rs.getString(2)))
                .list().stream().collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        if (doc.tags() != null) for (int n = 0; n < doc.tags().size(); n++) {
            var tag = doc.tags().get(n);
            String p = "tags[" + n + "]";
            if (tag == null) {
                errors.add(p + ": пустой объект");
                continue;
            }
            code(tag.code(), p + ".code", errors);
            text(tag.name(), 120, p + ".name", errors);
            text(tag.category(), 32, p + ".category", errors);
            if (!tagCodes.add(tag.code())) errors.add(p + ".code: дубликат");
            if (CATALOG_GROUP.equals(tag.category())) catalogGroups.add(tag.code());
            String existingCategory = existingTagCategories.get(tag.code());
            if (existingCategory != null && CATALOG_GROUP.equals(existingCategory) != CATALOG_GROUP.equals(tag.category()))
                errors.add(p + ".category: нельзя менять принадлежность существующего тега к CATALOG_GROUP");
        }
        if (doc.ingredients() == null || doc.ingredients().isEmpty())
            errors.add("ingredients: необходим непустой список");
        else for (int n = 0; n < doc.ingredients().size(); n++) {
            var i = doc.ingredients().get(n);
            String p = "ingredients[" + n + "]";
            if (i == null) {
                errors.add(p + ": пустой объект");
                continue;
            }
            code(i.code(), p + ".code", errors);
            text(i.name(), 160, p + ".name", errors);
            text(i.source(), 2000, p + ".source", errors);
            if (products.put(i.code(), i) != null) errors.add(p + ".code: дубликат");
            nutrition(i.kcal(), i.protein(), i.fat(), i.carbs(), p, errors);
            if (!Boolean.TRUE.equals(i.allergenReviewed())) errors.add(p + ".allergenReviewed: состав не проверен");
            if (i.allergens() == null) errors.add(p + ".allergens: нужен явный набор, в том числе пустой");
            else i.allergens().forEach((a, presence) -> {
                if (a == null || presence == null || !knownAllergens.contains(a) || !Set.of("CONTAINS", "MAY_CONTAIN").contains(presence))
                    errors.add(p + ".allergens: неизвестное значение");
            });
            number(i.price100g(), BigDecimal.ZERO, new BigDecimal("9999999999"), 4, p + ".price100g", errors);
            if (i.priceEffectiveAt() == null || i.priceEffectiveAt().isAfter(Instant.now()))
                errors.add(p + ".priceEffectiveAt: нужна действующая дата");
            text(i.priceSource(), 2000, p + ".priceSource", errors);
            if (i.code() != null && i.priceEffectiveAt() != null && i.price100g() != null) {
                var old = jdbc.sql("SELECT p.price_100g FROM ingredient_prices p JOIN ingredients i ON i.id=p.ingredient_id WHERE i.code=:code AND p.effective_at=:at")
                        .param("code", i.code()).param("at", Timestamp.from(i.priceEffectiveAt())).query(BigDecimal.class).optional();
                if (old.isPresent() && old.get().compareTo(i.price100g()) != 0)
                    errors.add(p + ".price100g: цена на эту дату уже существует; задайте новую дату");
            }
        }
        if (doc.dishes() == null || doc.dishes().isEmpty()) errors.add("dishes: необходим непустой список");
        else for (int n = 0; n < doc.dishes().size(); n++) {
            var d = doc.dishes().get(n);
            String p = "dishes[" + n + "]";
            if (d == null) {
                errors.add(p + ": пустой объект");
                continue;
            }
            code(d.code(), p + ".code", errors);
            if (!codes.add(d.code())) errors.add(p + ".code: дубликат");
            text(d.name(), 160, p + ".name", errors);
            text(d.description(), 5000, p + ".description", errors);
            if (d.difficulty() == null || d.difficulty() < 0 || d.difficulty() > 5) errors.add(p + ".difficulty: 0–5");
            if (d.cookMinutes() == null || d.cookMinutes() < 0 || d.cookMinutes() > 10080)
                errors.add(p + ".cookMinutes: неверное время");
            number(d.yieldGrams(), new BigDecimal("0.001"), new BigDecimal("999999999"), 3, p + ".yieldGrams", errors);
            number(d.portionGrams(), BigDecimal.ONE, new BigDecimal("2000"), 3, p + ".portionGrams", errors);
            nutrition(d.kcal(), d.protein(), d.fat(), d.carbs(), p, errors);
            text(d.nutritionBasis(), 3000, p + ".nutritionBasis", errors);
            text(d.imageAlt(), 500, p + ".imageAlt", errors);
            text(d.imageSource(), 2000, p + ".imageSource", errors);
            text(d.imageLicense(), 1000, p + ".imageLicense", errors);
            if (!validRecipeImage(resources, d.imagePath()))
                errors.add(p + ".imagePath: отсутствующий локальный ресурс");
            if (d.mealTypes() == null || d.mealTypes().isEmpty()) errors.add(p + ".mealTypes: нужен хотя бы один тип");
            if (doc.schemaVersion() == 2 && d.primaryFeedType() == null)
                errors.add(p + ".primaryFeedType: обязательная основная категория");
            if (d.primaryFeedType() != null && (d.mealTypes() == null || !d.mealTypes().contains(d.primaryFeedType())))
                errors.add(p + ".primaryFeedType: основной тип должен входить в mealTypes");
            if (d.primaryFeedType() == null && d.mealTypes() != null && d.mealTypes().size() > 1) {
                var previous = currentTypes.get(d.code());
                if (previous == null || !d.mealTypes().contains(previous))
                    errors.add(p + ".primaryFeedType: выберите основной тип для блюда с несколькими типами");
            }
            if (d.tags() != null && !tagCodes.containsAll(d.tags())) errors.add(p + ".tags: неизвестный тег");
            long groupCount = d.tags() == null ? 0 : d.tags().stream().filter(catalogGroups::contains).count();
            if (groupCount > 1 || (doc.schemaVersion() == 2 && groupCount != 1))
                errors.add(p + ".tags: нужна ровно одна основная группа CATALOG_GROUP");
            if (d.steps() == null || d.steps().isEmpty() || d.steps().stream().anyMatch(s -> s == null || s.isBlank()))
                errors.add(p + ".steps: нужны непустые шаги");
            if (d.ingredients() == null || d.ingredients().isEmpty()) errors.add(p + ".ingredients: нужен состав");
            else {
                var seen = new HashSet<String>();
                for (int a = 0; a < d.ingredients().size(); a++) {
                    var amount = d.ingredients().get(a);
                    if (amount == null) {
                        errors.add(p + ".ingredients[" + a + "]: пустой объект");
                        continue;
                    }
                    if (!products.containsKey(amount.ingredient()) || !seen.add(amount.ingredient()))
                        errors.add(p + ".ingredients[" + a + "]: неизвестный или повторный продукт");
                    number(amount.grams(), new BigDecimal("0.001"), new BigDecimal("999999999"), 3, p + ".ingredients[" + a + "].grams", errors);
                    if (d.portionGrams() != null && d.yieldGrams() != null && d.yieldGrams().signum() > 0 && amount.grams() != null &&
                            amount.grams().multiply(d.portionGrams()).divide(d.yieldGrams(), 3, java.math.RoundingMode.HALF_UP).signum() == 0)
                        errors.add(p + ".ingredients[" + a + "].grams: масса стандартной порции округляется до нуля");
                }
            }
        }
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        boolean exists = jdbc.sql("SELECT EXISTS(SELECT 1 FROM catalog_imports WHERE content_hash=:hash)").param("hash", hash).query(Boolean.class).single();
        int ic = doc.ingredients() == null ? 0 : doc.ingredients().size(), dc = doc.dishes() == null ? 0 : doc.dishes().size();
        if (!errors.isEmpty() || dryRun || exists)
            return new Report(errors.isEmpty(), dryRun, exists, ic, dc, List.copyOf(errors));
        for (var i : doc.ingredients()) writeIngredient(i);
        if (doc.tags() != null) for (var t : doc.tags())
            jdbc.sql("INSERT INTO tags(id,code,name,category) VALUES (:id,:code,:name,:category) ON CONFLICT(code) DO UPDATE SET name=excluded.name,category=excluded.category")
                    .param("id", id("tag", t.code())).param("code", t.code()).param("name", t.name()).param("category", t.category()).update();
        for (var d : doc.dishes()) writeDish(d);
        if (Boolean.TRUE.equals(doc.replaceActive()))
            jdbc.sql("UPDATE dishes SET active=false WHERE code NOT IN (:codes)").param("codes", doc.dishes().stream().map(Dish::code).toList()).update();
        jdbc.sql("INSERT INTO catalog_imports(content_hash,demonstration) VALUES (:h,:d)").param("h", hash).param("d", doc.demonstration()).update();
        catalog.incrementRevision();
        return new Report(true, false, false, ic, dc, List.of());
    }

    static boolean validRecipeImage(ResourceLoader resources, String path) {
        return path != null && path.matches("/images/[a-zA-Z0-9_/-]+\\.(svg|png|jpg|webp)")
                && resources.getResource("classpath:static" + path).exists();
    }

    private void writeIngredient(Product i) {
        UUID id = id("ingredient", i.code());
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

    private void writeDish(Dish d) throws Exception {
        jdbc.sql("INSERT INTO dishes(id,code) VALUES (:id,:code) ON CONFLICT(code) DO NOTHING").param("id", id("dish", d.code())).param("code", d.code()).update();
        var existing = jdbc.sql("SELECT id,primary_feed_type FROM dishes WHERE code=:code FOR UPDATE")
                .param("code", d.code())
                .query((rs, row) -> {
                    String type = rs.getString("primary_feed_type");
                    return new DishIdentity(rs.getObject("id", UUID.class), type == null ? null : MealType.valueOf(type));
                }).single();
        UUID dish = existing.id();
        MealType primary = d.primaryFeedType();
        if (primary == null && existing.primaryFeedType() != null && d.mealTypes().contains(existing.primaryFeedType()))
            primary = existing.primaryFeedType();
        if (primary == null && d.mealTypes().size() == 1) primary = d.mealTypes().iterator().next();
        if (primary == null)
            throw new IllegalArgumentException("Основная категория изменилась. Проверьте primaryFeedType: " + d.code());
        jdbc.sql("UPDATE dishes SET active=true, primary_feed_type=:type WHERE id=:id")
                .param("id", dish).param("type", primary.name()).update();
        // Per-dish canonical hash avoids spurious versions when only a price or another recipe changes.
        String basis = d.nutritionBasis() + "\n[import:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(d))) + "]";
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

    private record DishIdentity(UUID id, MealType primaryFeedType) {}

    public record Product(String code, String name, BigDecimal kcal, BigDecimal protein, BigDecimal fat,
                          BigDecimal carbs,
                          String source, Boolean allergenReviewed, Map<String, String> allergens, BigDecimal price100g,
                          Instant priceEffectiveAt, String priceSource) {
    }

    public record Amount(String ingredient, BigDecimal grams) {
    }

    public record Tag(String code, String name, String category) {
    }

    public record Dish(String code, String name, String description, Integer difficulty, Integer cookMinutes,
                       BigDecimal yieldGrams,
                       BigDecimal portionGrams, BigDecimal kcal, BigDecimal protein, BigDecimal fat, BigDecimal carbs,
                       String nutritionBasis, String imagePath, String imageAlt, String imageSource,
                       String imageLicense,
                       Set<MealType> mealTypes, List<Amount> ingredients, List<String> steps, Set<String> tags,
                       @com.fasterxml.jackson.annotation.JsonProperty(access = com.fasterxml.jackson.annotation.JsonProperty.Access.WRITE_ONLY)
                       MealType primaryFeedType) {
    }

    public record Document(int schemaVersion, boolean demonstration, List<Product> ingredients, List<Dish> dishes,
                           List<Tag> tags, Boolean replaceActive) {
    }

    public record Report(boolean valid, boolean dryRun, boolean alreadyImported, int ingredientCount, int dishCount,
                         List<String> errors) {
    }
}
