package ru.foodmanager.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.foodmanager.dto.IngredientSummary;
import ru.foodmanager.repository.CatalogLookupRepository;
import ru.foodmanager.repository.CatalogRepository;
import ru.foodmanager.service.discovery.DiscoveryService.Page;

import java.util.Map;
import java.util.UUID;

@Service
public class CatalogLookupService {
    private final CatalogLookupRepository lookups;
    private final CatalogRepository catalog;

    public CatalogLookupService(CatalogLookupRepository lookups, CatalogRepository catalog) {
        this.lookups = lookups;
        this.catalog = catalog;
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String, Object> referenceData() {
        var summary = catalog.summary();
        return Map.of("allergens", lookups.allergens(), "tags", lookups.tags(), "mealTypes", lookups.mealTypes(),
                "demoMode", summary.demonstration(), "catalogSize", summary.size());
    }

    @Transactional(readOnly = true)
    public CatalogRepository.Summary summary() {
        return catalog.summary();
    }

    @Transactional(readOnly = true)
    public Page<IngredientSummary> ingredients(String query, UUID cursor, int limit) {
        if (query.length() > 160 || limit < 1 || limit > 50) throw new IllegalArgumentException();
        var rows = lookups.ingredients(query, cursor, limit + 1);
        var items = rows.stream().limit(limit).toList();
        return new Page<>(items, rows.size() > limit ? items.getLast().id().toString() : null, 0, null);
    }
}

