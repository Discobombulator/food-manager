package ru.foodmanager.service.discovery;

import org.springframework.stereotype.Service;
import ru.foodmanager.repository.CatalogRepository.Recipe;

import java.util.*;

/**
 * One policy for discovery, generation, replacements and historical conflicts.
 */
@Service
public class EligibilityService {
    public Result evaluate(Recipe recipe, Restrictions restrictions) {
        return evaluate(candidate(recipe), restrictions);
    }

    public Result evaluateHistorical(Recipe recipe, Restrictions restrictions) {
        return evaluateHistorical(candidate(recipe), restrictions);
    }

    private static Dish candidate(Recipe recipe) {
        var ingredients = recipe.ingredients().stream()
                .map(component -> new Ingredient(component.id(), component.active(), component.reviewed(),
                        component.price100g() != null, component.allergens()))
                .toList();
        return new Dish(recipe.dishId(), recipe.active(), "PUBLISHED".equals(recipe.state()), ingredients);
    }

    public Result evaluate(Dish dish, Restrictions restrictions) {
        return evaluate(dish, restrictions, false);
    }

    /**
     * Historical recipes may be retired and use captured prices, but current restrictions always apply.
     */
    public Result evaluateHistorical(Dish dish, Restrictions restrictions) {
        return evaluate(dish, restrictions, true);
    }

    private Result evaluate(Dish dish, Restrictions restrictions, boolean historical) {
        var reasons = EnumSet.noneOf(Reason.class);
        if (!historical && !dish.active()) reasons.add(Reason.INACTIVE_DISH);
        if (!historical && !dish.published()) reasons.add(Reason.UNPUBLISHED);
        if (dish.ingredients().isEmpty()) reasons.add(Reason.EMPTY_COMPOSITION);
        for (var ingredient : dish.ingredients()) {
            if (!ingredient.active()) reasons.add(Reason.INACTIVE_INGREDIENT);
            if (!ingredient.allergenReviewed()) reasons.add(Reason.UNREVIEWED_ALLERGENS);
            if (!historical && !ingredient.hasCurrentPrice()) reasons.add(Reason.MISSING_PRICE);
            if (restrictions.excludedIngredients().contains(ingredient.id())) reasons.add(Reason.EXCLUDED_INGREDIENT);
            if (!Collections.disjoint(ingredient.allergens(), restrictions.allergens())) reasons.add(Reason.ALLERGEN);
        }
        return new Result(reasons.isEmpty(), Collections.unmodifiableSet(reasons));
    }

    public enum Reason {
        INACTIVE_DISH, UNPUBLISHED, INACTIVE_INGREDIENT, UNREVIEWED_ALLERGENS,
        MISSING_PRICE, EMPTY_COMPOSITION, EXCLUDED_INGREDIENT, ALLERGEN
    }

    public record Restrictions(Set<UUID> allergens, Set<UUID> excludedIngredients) {
        public Restrictions {
            allergens = Set.copyOf(allergens);
            excludedIngredients = Set.copyOf(excludedIngredients);
        }
    }

    // Both CONTAINS and MAY_CONTAIN must be included by the repository.
    public record Ingredient(UUID id, boolean active, boolean allergenReviewed,
                             boolean hasCurrentPrice, Set<UUID> allergens) {
        public Ingredient {
            allergens = Set.copyOf(allergens);
        }
    }

    public record Dish(UUID id, boolean active, boolean published, List<Ingredient> ingredients) {
        public Dish {
            ingredients = List.copyOf(ingredients);
        }
    }

    public record Result(boolean eligible, Set<Reason> reasons) {
    }
}
