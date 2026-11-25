package ru.foodmanager.dto;

import java.util.UUID;

public record IngredientSummary(UUID id, String code, String name) {}
