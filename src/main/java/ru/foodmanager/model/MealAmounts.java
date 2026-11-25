package ru.foodmanager.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public final class MealAmounts {
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private MealAmounts() {}

    private static void positive(BigDecimal v) {
        if (v == null || v.signum() <= 0) throw new IllegalArgumentException("Positive amount required");
    }

    private static void nonnegative(BigDecimal v) {
        if (v == null || v.signum() < 0) throw new IllegalArgumentException("Nonnegative amount required");
    }

    public record Nutrition(BigDecimal kcal, BigDecimal protein, BigDecimal fat, BigDecimal carbs) {
        public Nutrition {
            for (var value : List.of(kcal, protein, fat, carbs)) nonnegative(value);
        }

        private static BigDecimal scale(BigDecimal value, BigDecimal grams) {
            return value.multiply(grams).divide(HUNDRED);
        }

        public Nutrition forPortion(BigDecimal grams) {
            positive(grams);
            return new Nutrition(scale(kcal, grams), scale(protein, grams), scale(fat, grams), scale(carbs, grams));
        }

        public Nutrition plus(Nutrition other) {
            return new Nutrition(kcal.add(other.kcal), protein.add(other.protein), fat.add(other.fat), carbs.add(other.carbs));
        }
    }

    public record Ingredient(UUID id, String name, BigDecimal recipeGrams, BigDecimal price100g,
                             Instant priceEffectiveAt, String priceSource) {
        public Ingredient {
            Objects.requireNonNull(id);
            Objects.requireNonNull(name);
            Objects.requireNonNull(priceEffectiveAt);
            Objects.requireNonNull(priceSource);
            positive(recipeGrams);
            nonnegative(price100g);
        }
    }

    public record Snapshot(UUID ingredientId, String name, BigDecimal requiredGrams, BigDecimal price100g,
                           Instant priceEffectiveAt, String priceSource) {
        public Snapshot {
            Objects.requireNonNull(ingredientId);
            Objects.requireNonNull(name);
            Objects.requireNonNull(priceEffectiveAt);
            Objects.requireNonNull(priceSource);
            positive(requiredGrams);
            nonnegative(price100g);
        }

        public BigDecimal cost() {
            return requiredGrams.multiply(price100g).divide(HUNDRED);
        }
    }

    public record ShoppingItem(UUID ingredientId, String name, BigDecimal grams, BigDecimal cost,
                               Set<Instant> priceDates) {
    }
}
