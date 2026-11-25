package ru.foodmanager.dto;

import ru.foodmanager.model.MealType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

public record CatalogDocument(int schemaVersion, boolean demonstration, List<Product> ingredients, List<Dish> dishes,
                              List<Tag> tags, Boolean replaceActive) {
    public static final String CATALOG_GROUP = "CATALOG_GROUP";

    public record Product(String code, String name, BigDecimal kcal, BigDecimal protein, BigDecimal fat,
                          BigDecimal carbs,
                          String source, Boolean allergenReviewed, Map<String, String> allergens, BigDecimal price100g,
                          Instant priceEffectiveAt, String priceSource) {
    }

    public record Amount(String ingredient, BigDecimal grams) {
    }

    public record Tag(String code, String name, String category) {
    }

    public record Dish(String code, String name, String description, Integer difficulty, Integer cookMinutes,
                       BigDecimal yieldGrams,
                       BigDecimal portionGrams, BigDecimal kcal, BigDecimal protein, BigDecimal fat, BigDecimal carbs,
                       String nutritionBasis, String imagePath, String imageAlt, String imageSource,
                       String imageLicense,
                       Set<MealType> mealTypes, List<Amount> ingredients, List<String> steps, Set<String> tags,
                       @com.fasterxml.jackson.annotation.JsonProperty(access = com.fasterxml.jackson.annotation.JsonProperty.Access.WRITE_ONLY)
                       MealType primaryFeedType) {
    }
}
