package ru.foodmanager.service.calculation;

import ru.foodmanager.model.MealAmounts.Ingredient;
import ru.foodmanager.model.MealAmounts.ShoppingItem;
import ru.foodmanager.model.MealAmounts.Snapshot;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;

/**
 * Exact decimal calculations. API formatting is deliberately separate.
 */
public final class MealCalculation {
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

}
