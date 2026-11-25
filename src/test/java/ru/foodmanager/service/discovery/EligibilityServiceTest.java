package ru.foodmanager.service.discovery;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static ru.foodmanager.service.discovery.EligibilityService.*;

class EligibilityServiceTest {
    private final EligibilityService policy = new EligibilityService();
    private final UUID milk = UUID.randomUUID(), ingredient = UUID.randomUUID();

    @Test
    void allergensAndExclusionsAreHardRestrictions() {
        var dish = new Dish(UUID.randomUUID(), true, true,
                List.of(new Ingredient(ingredient, true, true, true, Set.of(milk))));
        assertThat(policy.evaluate(dish, new Restrictions(Set.of(milk), Set.of())).reasons()).contains(Reason.ALLERGEN);
        assertThat(policy.evaluate(dish, new Restrictions(Set.of(), Set.of(ingredient))).reasons()).contains(Reason.EXCLUDED_INGREDIENT);
        assertThat(policy.evaluate(dish, new Restrictions(Set.of(), Set.of())).eligible()).isTrue();
    }

    @Test
    void unknownCompositionNeverMeansSafe() {
        var dish = new Dish(UUID.randomUUID(), true, true,
                List.of(new Ingredient(ingredient, true, false, false, Set.of())));
        assertThat(policy.evaluate(dish, new Restrictions(Set.of(), Set.of())).reasons())
                .contains(Reason.UNREVIEWED_ALLERGENS, Reason.MISSING_PRICE);
        assertThat(policy.evaluate(new Dish(UUID.randomUUID(), true, true, List.of()),
                new Restrictions(Set.of(), Set.of())).reasons()).contains(Reason.EMPTY_COMPOSITION);
    }

    @Test
    void retiredRecipeRemainsReadableButNewAllergyStillConflicts() {
        var dish = new Dish(UUID.randomUUID(), false, false,
                List.of(new Ingredient(ingredient, true, true, false, Set.of(milk))));
        assertThat(policy.evaluateHistorical(dish, new Restrictions(Set.of(), Set.of())).eligible()).isTrue();
        assertThat(policy.evaluateHistorical(dish, new Restrictions(Set.of(milk), Set.of())).reasons()).containsExactly(Reason.ALLERGEN);
    }
}
