package ru.foodmanager.service.calculation;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static ru.foodmanager.model.MealAmounts.*;
import static ru.foodmanager.service.calculation.MealCalculation.*;

class MealCalculationTest {
    private final UUID ingredient = UUID.randomUUID();
    private final Instant date = Instant.parse("2026-11-11T00:00:00Z");

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    @Test
    void specificationControlExample() {
        // 400 g at 60 RUB/100 g costs 240 RUB; finished yield is 800 g.
        var recipe = List.of(new Ingredient(ingredient, "Контрольный продукт", d("400"), d("60"), date, "Тест"));
        var snapshots = snapshot(recipe, d("800"), d("250"));
        assertThat(snapshots.getFirst().requiredGrams()).isEqualByComparingTo("125");
        assertThat(cost(snapshots)).isEqualByComparingTo("75");
        assertThat(new Nutrition(d("150"), d("10"), d("5"), d("20")).forPortion(d("250")).kcal())
                .isEqualByComparingTo("375");
    }

    @Test
    void shoppingAggregatesRowCostsInsteadOfChoosingOnePrice() {
        var rows = List.of(new Snapshot(ingredient, "Продукт", d("125"), d("60"), date, "Старая цена"),
                new Snapshot(ingredient, "Продукт", d("100"), d("80"), date.plusSeconds(86400), "Новая цена"));
        var result = shoppingList(rows).getFirst();
        assertThat(result.grams()).isEqualByComparingTo("225");
        assertThat(result.cost()).isEqualByComparingTo("155");
        assertThat(result.priceDates()).hasSize(2);
    }

    @Test
    void portionUsesRecipeNotPreviouslyRoundedSnapshot() {
        var recipe = List.of(new Ingredient(ingredient, "Продукт", d("100"), d("9"), date, "Тест"));
        assertThat(snapshot(recipe, d("300"), d("1")).getFirst().requiredGrams()).isEqualByComparingTo("0.333");
        assertThat(snapshot(recipe, d("300"), d("3")).getFirst().requiredGrams()).isEqualByComparingTo("1.000");
    }

    @Test
    void rejectsMassThatRoundsToZeroAndInvalidPortions() {
        var recipe = List.of(new Ingredient(ingredient, "Продукт", d("0.001"), d("9"), date, "Тест"));
        assertThatThrownBy(() -> snapshot(recipe, d("2000"), d("1"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> snapshot(recipe, d("2000"), d("2001"))).isInstanceOf(IllegalArgumentException.class);
    }
}
