package ru.foodmanager.catalog;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/reference-data")
public class ReferenceController {
    private final JdbcClient jdbc;
    private final CatalogRepository catalog;

    public ReferenceController(JdbcClient jdbc, CatalogRepository catalog) {
        this.jdbc = jdbc;
        this.catalog = catalog;
    }

    @GetMapping
    Map<String, Object> get() {
        var summary = catalog.summary();
        return Map.of("allergens", jdbc.sql("SELECT id,code,name FROM allergens ORDER BY name").query().listOfRows(),
                "tags", jdbc.sql("SELECT id,code,name,category FROM tags ORDER BY name").query().listOfRows(),
                "mealTypes", jdbc.sql("SELECT code,name FROM meal_types ORDER BY sort_order").query().listOfRows(),
                "demoMode", summary.demonstration(), "catalogSize", summary.size());
    }
}
