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

    public ReferenceController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    Map<String, Object> get() {
        return Map.of("allergens", jdbc.sql("SELECT id,code,name FROM allergens ORDER BY name").query().listOfRows(),
                "tags", jdbc.sql("SELECT id,code,name,category FROM tags ORDER BY name").query().listOfRows(),
                "mealTypes", jdbc.sql("SELECT code,name FROM meal_types ORDER BY sort_order").query().listOfRows(),
                "demoMode", jdbc.sql("SELECT EXISTS(SELECT 1 FROM catalog_imports WHERE demonstration)").query(Boolean.class).single(),
                "catalogSize", jdbc.sql("SELECT count(*) FROM dishes d JOIN dish_versions v ON v.dish_id=d.id AND v.state='PUBLISHED' WHERE d.active").query(Integer.class).single());
    }
}
