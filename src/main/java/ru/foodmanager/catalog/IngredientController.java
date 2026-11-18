package ru.foodmanager.catalog;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ru.foodmanager.discovery.DiscoveryService.Page;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/ingredients")
public class IngredientController {
    private final JdbcClient jdbc;

    public IngredientController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    Page<Ingredient> search(@RequestParam(defaultValue = "") String q, @RequestParam(required = false) UUID cursor, @RequestParam(defaultValue = "20") int limit) {
        if (q.length() > 160 || limit < 1 || limit > 50) throw new IllegalArgumentException();
        var rows = jdbc.sql("SELECT id,code,name FROM ingredients WHERE active AND position(lower(:q) in lower(name))>0 AND (:after::uuid IS NULL OR id>:after::uuid) ORDER BY id LIMIT :limit")
                .param("q", q).param("after", cursor, java.sql.Types.OTHER).param("limit", limit + 1)
                .query((rs, row) -> new Ingredient(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name"))).list();
        boolean more = rows.size() > limit;
        var items = rows.stream().limit(limit).toList();
        return new Page<>(items, more ? items.getLast().id().toString() : null, 0, null);
    }

    public record Ingredient(UUID id, String code, String name) {
    }
}
