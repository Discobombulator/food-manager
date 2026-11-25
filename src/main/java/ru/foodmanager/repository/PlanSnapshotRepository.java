package ru.foodmanager.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import ru.foodmanager.model.MealAmounts.Snapshot;

import java.sql.Timestamp;
import java.util.*;

@Repository
public class PlanSnapshotRepository {
    private final JdbcClient jdbc;
    private final JdbcTemplate batchJdbc;
    private final PlanItemIngredientRepository entities;

    PlanSnapshotRepository(JdbcClient jdbc, JdbcTemplate batchJdbc, PlanItemIngredientRepository entities) {
        this.jdbc = jdbc;
        this.batchJdbc = batchJdbc;
        this.entities = entities;
    }

    public List<Snapshot> forItem(UUID item) {
        return entities.findForItem(item).stream().map(PlanItemIngredientRepository.Row::view).toList();
    }

    public void replace(UUID item, List<Snapshot> snapshots) {
        jdbc.sql("DELETE FROM plan_item_ingredients WHERE item_id=:id").param("id", item).update();
        insert(item, snapshots);
    }

    public Map<UUID, List<Snapshot>> forPlan(UUID plan) {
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

    public void insert(UUID item, List<Snapshot> rows) {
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

}
