package ru.foodmanager.calculation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;

/**
 * Exact decimal calculations. API formatting is deliberately separate.
 */
public final class MealCalculation {
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private MealCalculation() {
    }

    public static List<Snapshot> snapshot(List<Ingredient> ingredients, BigDecimal yieldGrams, BigDecimal portionGrams) {
        positive(yieldGrams);
        if (portionGrams == null || portionGrams.compareTo(BigDecimal.ONE) < 0
                || portionGrams.compareTo(new BigDecimal("2000")) > 0) {
            throw new IllegalArgumentException("Portion must be between 1 and 2000 grams");
        }
        if (ingredients.isEmpty()) throw new IllegalArgumentException("Recipe must contain ingredients");
        var seen = new HashSet<UUID>();
        return ingredients.stream().map(i -> {
            if (!seen.add(i.id())) throw new IllegalArgumentException("Duplicate recipe ingredient");
            var mass = i.recipeGrams().multiply(portionGrams).divide(yieldGrams, 3, RoundingMode.HALF_UP);
            return new Snapshot(i.id(), i.name(), mass, i.price100g(), i.priceEffectiveAt(), i.priceSource());
        }).toList();
    }

    public static BigDecimal cost(List<Snapshot> snapshots) {
        return snapshots.stream().map(Snapshot::cost).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public static List<ShoppingItem> shoppingList(List<Snapshot> snapshots) {
        var grouped = new LinkedHashMap<UUID, List<Snapshot>>();
        snapshots.forEach(s -> grouped.computeIfAbsent(s.ingredientId(), ignored -> new ArrayList<>()).add(s));
        return grouped.entrySet().stream().map(e -> {
            var rows = e.getValue();
            var dates = new TreeSet<Instant>();
            rows.forEach(s -> dates.add(s.priceEffectiveAt()));
            return new ShoppingItem(e.getKey(), rows.getFirst().name(),
                    rows.stream().map(Snapshot::requiredGrams).reduce(BigDecimal.ZERO, BigDecimal::add),
                    cost(rows), Collections.unmodifiableSet(dates));
        }).toList();
    }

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
