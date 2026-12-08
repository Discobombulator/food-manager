package ru.foodmanager.repository;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import ru.foodmanager.model.MealAmounts.Nutrition;
import ru.foodmanager.model.MealType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class MealDiaryRepository {
    private static final String ITEMS = """
            SELECT p.id AS plan_id, p.start_date, p.start_date + (i.day_index - 1) AS meal_date,
                   i.id, i.meal_type, i.portion_grams, e.grams,
                   v.id AS version_id, v.name, v.kcal_100g, v.protein_100g, v.fat_100g, v.carbs_100g
            FROM meal_plans p
            JOIN meal_plan_items i ON i.plan_id = p.id
            LEFT JOIN meal_diary_entries e ON e.item_id = i.id
            JOIN dish_versions v ON v.id = COALESCE(e.dish_version_id, i.dish_version_id)
            WHERE p.user_id = :user
            """;
    private static final String ORDER = """
            ORDER BY meal_date, p.start_date, p.created_at, p.id,
                     CASE i.meal_type WHEN 'BREAKFAST' THEN 1 WHEN 'LUNCH' THEN 2
                                      WHEN 'SNACK' THEN 3 ELSE 4 END
            """;
    private static final RowMapper<Slot> SLOT = (rs, row) -> new Slot(
            rs.getObject("id", UUID.class), rs.getObject("plan_id", UUID.class),
            rs.getObject("start_date", LocalDate.class), rs.getObject("meal_date", LocalDate.class),
            MealType.valueOf(rs.getString("meal_type")), rs.getBigDecimal("portion_grams"),
            rs.getObject("grams", Integer.class), rs.getObject("version_id", UUID.class),
            rs.getString("name"), new Nutrition(rs.getBigDecimal("kcal_100g"), rs.getBigDecimal("protein_100g"),
                    rs.getBigDecimal("fat_100g"), rs.getBigDecimal("carbs_100g")));

    private final JdbcClient jdbc;

    MealDiaryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Slot> forPlan(UUID user, UUID plan) {
        return jdbc.sql(ITEMS + " AND p.id = :plan " + ORDER)
                .param("user", user).param("plan", plan).query(SLOT).list();
    }

    public List<Slot> between(UUID user, LocalDate start, LocalDate end) {
        return jdbc.sql(ITEMS + """
                AND p.start_date BETWEEN :earliestStart AND :end
                AND p.start_date + (i.day_index - 1) BETWEEN :start AND :end
                """ + ORDER).param("user", user).param("earliestStart", start.minusDays(6))
                .param("start", start).param("end", end).query(SLOT).list();
    }

    public Optional<Slot> findSlot(UUID user, UUID plan, UUID item) {
        return jdbc.sql(ITEMS + " AND p.id = :plan AND i.id = :item")
                .param("user", user).param("plan", plan).param("item", item).query(SLOT).optional();
    }

    public void record(UUID item, UUID version, int grams) {
        jdbc.sql("""
                INSERT INTO meal_diary_entries (item_id, dish_version_id, grams) VALUES (:item, :version, :grams)
                ON CONFLICT (item_id) DO UPDATE SET grams = EXCLUDED.grams
                """).param("item", item).param("version", version).param("grams", grams).update();
    }

    public void clear(UUID item) {
        jdbc.sql("DELETE FROM meal_diary_entries WHERE item_id = :item").param("item", item).update();
    }

    public record Slot(UUID id, UUID planId, LocalDate planStart, LocalDate date, MealType mealType,
                       BigDecimal plannedGrams, Integer grams, UUID versionId, String name, Nutrition nutrition100g) {
    }
}
