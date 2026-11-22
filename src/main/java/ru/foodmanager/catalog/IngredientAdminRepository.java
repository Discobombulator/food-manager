package ru.foodmanager.catalog;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;
import ru.foodmanager.api.ApiException;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Repository
class IngredientAdminRepository {
    private final JdbcClient jdbc;

    IngredientAdminRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<Entry> search(String query, long offset, int limit) {
        return jdbc.sql("""
                SELECT id,code,name,active FROM ingredients
                WHERE position(lower(:q) in lower(name))>0 OR position(lower(:q) in lower(code))>0
                ORDER BY lower(name),id OFFSET :offset LIMIT :limit
                """).param("q", query).param("offset", offset).param("limit", limit).query(Entry.class).list();
    }

    List<AllergenChoice> allergenChoices() {
        return jdbc.sql("SELECT code,name FROM allergens ORDER BY name,code").query(AllergenChoice.class).list();
    }

    List<Allergen> allergens(UUID id) {
        return jdbc.sql("""
                SELECT a.code, ia.presence FROM ingredient_allergens ia JOIN allergens a ON a.id=ia.allergen_id
                WHERE ia.ingredient_id=:id ORDER BY a.code
                """).param("id", id).query(Allergen.class).list();
    }

    void replaceAllergens(UUID id, Map<String, IngredientAdminService.Presence> allergens) {
        jdbc.sql("DELETE FROM ingredient_allergens WHERE ingredient_id=:id").param("id", id).update();
        for (var allergen : allergens.entrySet()) {
            int inserted = jdbc.sql("""
                    INSERT INTO ingredient_allergens SELECT :id,id,:presence FROM allergens WHERE code=:code
                    """).param("id", id).param("presence", allergen.getValue().name()).param("code", allergen.getKey()).update();
            if (inserted == 0)
                throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_ALLERGEN", "Неизвестный аллерген");
        }
    }

    List<Price> prices(UUID id) {
        return jdbc.sql("""
                SELECT price_100g AS amount, effective_at, source
                FROM ingredient_prices WHERE ingredient_id=:id ORDER BY effective_at DESC
                """).param("id", id).query(Price.class).list();
    }

    boolean appendPrice(UUID id, IngredientAdminService.NewPrice price) {
        return jdbc.sql("""
                INSERT INTO ingredient_prices(id,ingredient_id,price_100g,currency,effective_at,source)
                VALUES (:priceId,:id,:amount,'RUB',:time,:source)
                ON CONFLICT(ingredient_id,effective_at) DO NOTHING
                """).param("priceId", UUID.randomUUID()).param("id", id).param("amount", price.amount())
                .param("time", Timestamp.from(price.effectiveAt().toInstant())).param("source", price.source()).update() == 1;
    }

    boolean referenced(UUID id) {
        return jdbc.sql("""
                SELECT EXISTS(SELECT 1 FROM dish_ingredients WHERE ingredient_id=:id)
                    OR EXISTS(SELECT 1 FROM plan_item_ingredients WHERE ingredient_id=:id)
                    OR EXISTS(SELECT 1 FROM user_excluded_ingredients WHERE ingredient_id=:id)
                    OR EXISTS(SELECT 1 FROM ingredient_prices WHERE ingredient_id=:id)
                """).param("id", id).query(Boolean.class).single();
    }

    public record Ingredient(UUID id, String code, String name, BigDecimal kcal, BigDecimal protein,
                             BigDecimal fat, BigDecimal carbs, String nutritionSource, boolean allergenReviewed, boolean active) {}

    public record Allergen(String code, String presence) {}

    public record AllergenChoice(String code, String name) {}

    public record Entry(UUID id, String code, String name, boolean active) {}

    public record Price(BigDecimal amount, OffsetDateTime effectiveAt, String source) {}
}
