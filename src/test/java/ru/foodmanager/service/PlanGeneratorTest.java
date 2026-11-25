package ru.foodmanager.service;

import org.junit.jupiter.api.Test;
import ru.foodmanager.model.MealType;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static ru.foodmanager.service.PlanGenerator.*;

class PlanGeneratorTest {
    private final PlanGenerator generator = new PlanGenerator();

    private List<Candidate> candidates() {
        return Arrays.stream(MealType.values()).map(m -> new Candidate(UUID.randomUUID(), UUID.randomUUID(), Set.of(m), 0)).toList();
    }

    @Test
    void generatesExactlyFourMealsPerDayWithExplicitRepeats() {
        var pool = candidates();
        var one = generator.generate(1, 42, pool);
        assertThat(one.items()).hasSize(4);
        assertThat(one.repeatedDishes()).isFalse();
        var week = generator.generate(7, 42, pool);
        assertThat(week.items()).hasSize(28);
        assertThat(week.repeatedDishes()).isTrue();
        for (int day = 1; day <= 7; day++) {
            int index = day;
            assertThat(week.items().stream().filter(i -> i.dayIndex() == index).map(Selection::mealType))
                    .containsExactly(MealType.values());
        }
    }

    @Test
    void missingBreakfastReturnsCountsWithoutPartialPlan() {
        var pool = candidates().stream().filter(c -> !c.meals().contains(MealType.BREAKFAST)).toList();
        assertThatThrownBy(() -> generator.generate(7, 1, pool)).isInstanceOfSatisfying(InsufficientCandidates.class,
                error -> assertThat(error.missingMealTypes()).containsExactly(MealType.BREAKFAST));
    }

    @Test
    void deterministicEvenWhenRepositoryOrderChanges() {
        var pool = new ArrayList<Candidate>();
        for (int i = 0; i < 5; i++)
            pool.add(new Candidate(UUID.randomUUID(), UUID.randomUUID(), Set.of(MealType.values()), i % 2));
        var original = generator.generate(7, 100, pool);
        Collections.reverse(pool);
        assertThat(generator.generate(7, 100, pool)).isEqualTo(original);
    }

    @Test
    void prefersDifferentDishesWithinDay() {
        var pool = new ArrayList<Candidate>();
        for (int i = 0; i < 4; i++)
            pool.add(new Candidate(UUID.randomUUID(), UUID.randomUUID(), Set.of(MealType.values()), 0));
        assertThat(generator.generate(1, 42, pool).items().stream().map(s -> s.candidate().dishId()).distinct()).hasSize(4);
    }
}
