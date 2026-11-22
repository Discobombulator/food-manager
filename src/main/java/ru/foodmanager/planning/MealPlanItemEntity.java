package ru.foodmanager.planning;

import jakarta.persistence.*;
import ru.foodmanager.planning.PlanGenerator.MealType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

@Entity
@Table(name = "meal_plan_items")
class MealPlanItemEntity {
    @Id
    private UUID id;
    @Column(updatable = false)
    private UUID planId;
    @Column(updatable = false)
    private short dayIndex;
    @Enumerated(EnumType.STRING)
    @Column(updatable = false)
    private MealType mealType;
    private UUID dishVersionId;
    @Column(columnDefinition = "positive_mass")
    private BigDecimal portionGrams;

    protected MealPlanItemEntity() {}

    MealPlanItemEntity(UUID id, UUID planId, int dayIndex, MealType mealType, UUID dishVersionId, BigDecimal portionGrams) {
        this.id = id;
        this.planId = planId;
        this.dayIndex = (short) dayIndex;
        this.mealType = mealType;
        replace(dishVersionId, portionGrams);
    }

    void replace(UUID versionId, BigDecimal grams) {
        dishVersionId = versionId;
        portionGrams = grams.setScale(3, RoundingMode.HALF_UP);
    }

    PlanningService.Item view() {
        return new PlanningService.Item(id, dayIndex, mealType, dishVersionId, portionGrams);
    }
}
