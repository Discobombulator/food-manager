package ru.foodmanager.controller.api;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.foodmanager.service.CatalogLookupService;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/reference-data")
public class ReferenceController {
    private final CatalogLookupService lookups;

    public ReferenceController(CatalogLookupService lookups) {
        this.lookups = lookups;
    }

    @GetMapping
    Map<String, Object> get() {
        return lookups.referenceData();
    }
}
