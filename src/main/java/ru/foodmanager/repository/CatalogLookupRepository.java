package ru.foodmanager.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import ru.foodmanager.dto.IngredientSummary;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Repository
public class CatalogLookupRepository {
    private final JdbcClient jdbc;

    CatalogLookupRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Map<String, Object>> allergens() {
        return jdbc.sql("SELECT id,code,name FROM allergens ORDER BY name").query().listOfRows();
    }

    public List<Map<String, Object>> tags() {
        return jdbc.sql("SELECT id,code,name,category FROM tags ORDER BY name").query().listOfRows();
    }

    public List<Map<String, Object>> mealTypes() {
        return jdbc.sql("SELECT code,name FROM meal_types ORDER BY sort_order").query().listOfRows();
    }

    public List<IngredientSummary> ingredients(String query, UUID cursor, int limit) {
        return jdbc.sql("SELECT id,code,name FROM ingredients WHERE active AND position(lower(:q) in lower(name))>0 AND (:after::uuid IS NULL OR id>:after::uuid) ORDER BY id LIMIT :limit")
                .param("q", query).param("after", cursor, java.sql.Types.OTHER).param("limit", limit)
                .query((rs, row) -> new IngredientSummary(rs.getObject("id", UUID.class),
                        rs.getString("code"), rs.getString("name"))).list();
    }
}

