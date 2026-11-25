package ru.foodmanager.service;

import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.foodmanager.dto.CatalogDocument.*;
import ru.foodmanager.dto.CatalogDocument;
import ru.foodmanager.importer.CatalogParser;
import ru.foodmanager.model.MealType;
import ru.foodmanager.repository.CatalogImportRepository;
import ru.foodmanager.repository.CatalogRepository;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.*;

/**
 * Catalog import with shared validation for preview and publication.
 */
@Service
public class CatalogImportService {
    private final CatalogParser parser;
    private final Clock clock;

    private final ResourceLoader resources;
    private final CatalogRepository catalog;
    private final CatalogImportRepository imports;

    public CatalogImportService(CatalogParser parser, Clock clock, ResourceLoader resources, CatalogRepository catalog, CatalogImportRepository imports) {
        this.parser = parser;
        this.clock = clock;

        this.resources = resources;
        this.catalog = catalog;
        this.imports = imports;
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
        boolean initialized = imports.initialized();
        return initialized ? Optional.empty() : Optional.of(importCatalog(bytes, false, true));
    }

    private Report importCatalog(byte[] bytes, boolean dryRun, boolean allowDemo) throws Exception {
        CatalogDocument doc;
        try {
            doc = parser.parse(bytes);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return new Report(false, dryRun, false, 0, 0, List.of("JSON: " + e.getOriginalMessage()));
        }
        if (doc == null) return new Report(false, dryRun, false, 0, 0, List.of("JSON: требуется объект каталога"));
        var errors = new ArrayList<String>();
        if (doc.schemaVersion() != 1 && doc.schemaVersion() != 2)
            errors.add("schemaVersion: ожидается 1 или 2");
        if (doc.demonstration() && !allowDemo) errors.add("demonstration: тестовый каталог разрешён только явно");
        var currentTypes = imports.primaryTypes();
        var knownAllergens = imports.allergenCodes();
        var products = new HashMap<String, Product>();
        var codes = new HashSet<String>();
        var tagCodes = new HashSet<String>();
        var catalogGroups = new HashSet<String>();
        var existingTagCategories = imports.tagCategories();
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
            if (CatalogDocument.CATALOG_GROUP.equals(tag.category())) catalogGroups.add(tag.code());
            String existingCategory = existingTagCategories.get(tag.code());
            if (existingCategory != null && CatalogDocument.CATALOG_GROUP.equals(existingCategory) != CatalogDocument.CATALOG_GROUP.equals(tag.category()))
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
            if (i.priceEffectiveAt() == null || i.priceEffectiveAt().isAfter(clock.instant()))
                errors.add(p + ".priceEffectiveAt: нужна действующая дата");
            text(i.priceSource(), 2000, p + ".priceSource", errors);
            if (i.code() != null && i.priceEffectiveAt() != null && i.price100g() != null) {
                var old = imports.price(i.code(), i.priceEffectiveAt());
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
        boolean exists = imports.imported(hash);
        int ic = doc.ingredients() == null ? 0 : doc.ingredients().size(), dc = doc.dishes() == null ? 0 : doc.dishes().size();
        if (!errors.isEmpty() || dryRun || exists)
            return new Report(errors.isEmpty(), dryRun, exists, ic, dc, List.copyOf(errors));
        for (var i : doc.ingredients()) imports.writeIngredient(i);
        if (doc.tags() != null) for (var t : doc.tags())
            imports.writeTag(t);
        for (var d : doc.dishes()) writeDish(d);
        if (Boolean.TRUE.equals(doc.replaceActive()))
            imports.deactivateExcept(doc.dishes().stream().map(Dish::code).toList());
        imports.recordImport(hash, doc.demonstration());
        catalog.incrementRevision();
        return new Report(true, false, false, ic, dc, List.of());
    }

    static boolean validRecipeImage(ResourceLoader resources, String path) {
        return path != null && path.matches("/images/[a-zA-Z0-9_/-]+\\.(svg|png|jpg|webp)")
                && resources.getResource("classpath:static" + path).exists();
    }

    private void writeDish(Dish d) throws Exception {
        var existing = imports.lockDish(d);
        UUID dish = existing.id();
        MealType primary = d.primaryFeedType();
        if (primary == null && existing.primaryFeedType() != null && d.mealTypes().contains(existing.primaryFeedType()))
            primary = existing.primaryFeedType();
        if (primary == null && d.mealTypes().size() == 1) primary = d.mealTypes().iterator().next();
        if (primary == null)
            throw new IllegalArgumentException("Основная категория изменилась. Проверьте primaryFeedType: " + d.code());
        imports.activate(dish, primary);
        // Per-dish canonical hash avoids spurious versions when only a price or another recipe changes.
        String basis = d.nutritionBasis() + "\n[import:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(parser.serializeRecipe(d))) + "]";
        imports.publishVersion(dish, d, basis);
    }





    public record Report(boolean valid, boolean dryRun, boolean alreadyImported, int ingredientCount, int dishCount,
                         List<String> errors) {
    }
}
