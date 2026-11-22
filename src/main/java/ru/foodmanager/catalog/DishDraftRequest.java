package ru.foodmanager.catalog;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import ru.foodmanager.planning.PlanGenerator.MealType;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;

record DishDraftRequest(
        @NotBlank @Size(max = 160) String name,
        @NotNull @Size(max = 10000) String description,
        @NotNull @Min(0) @Max(5) Integer difficulty,
        @NotNull @Min(0) Integer cookMinutes,
        @NotNull @Positive @Digits(integer = 9, fraction = 3) BigDecimal yieldGrams,
        @NotNull @DecimalMin("1") @DecimalMax("2000") @Digits(integer = 4, fraction = 3) BigDecimal portionGrams,
        @NotNull @PositiveOrZero @Digits(integer = 8, fraction = 4) BigDecimal kcal,
        @NotNull @PositiveOrZero @DecimalMax("100") @Digits(integer = 3, fraction = 4) BigDecimal protein,
        @NotNull @PositiveOrZero @DecimalMax("100") @Digits(integer = 3, fraction = 4) BigDecimal fat,
        @NotNull @PositiveOrZero @DecimalMax("100") @Digits(integer = 3, fraction = 4) BigDecimal carbs,
        @NotNull @Size(max = 4000) String nutritionBasis,
        @NotNull @Size(max = 500) String imagePath,
        @NotNull @Size(max = 500) String imageAlt,
        @NotNull @Size(max = 2000) String imageSource,
        @NotNull @Size(max = 500) String imageLicense,
        @NotEmpty Set<@NotNull MealType> mealTypes,
        @NotNull MealType primaryFeedType,
        @NotEmpty @Size(max = 100) List<@Valid @NotNull Amount> ingredients,
        @NotEmpty @Size(max = 100) List<@NotBlank @Size(max = 4000) String> steps,
        @NotNull @Size(max = 100) Set<@NotNull UUID> tagIds) {

    record Amount(@NotNull UUID ingredientId,
                  @NotNull @Positive @Digits(integer = 9, fraction = 3) BigDecimal grams) {}
}
