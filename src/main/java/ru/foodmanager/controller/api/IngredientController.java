package ru.foodmanager.controller.api;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ru.foodmanager.dto.IngredientSummary;
import ru.foodmanager.service.CatalogLookupService;
import ru.foodmanager.service.discovery.DiscoveryService.Page;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/ingredients")
public class IngredientController {
    private final CatalogLookupService lookups;

    public IngredientController(CatalogLookupService lookups) {
        this.lookups = lookups;
    }

    @GetMapping
    Page<IngredientSummary> search(@RequestParam(defaultValue = "") String q, @RequestParam(required = false) UUID cursor, @RequestParam(defaultValue = "20") int limit) {
        return lookups.ingredients(q, cursor, limit);
    }


}


