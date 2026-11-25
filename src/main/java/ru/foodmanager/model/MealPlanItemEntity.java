package ru.foodmanager.model;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

@Entity
@Table(name = "meal_plan_items")
public class MealPlanItemEntity {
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

    public MealPlanItemEntity(UUID id, UUID planId, int dayIndex, MealType mealType, UUID dishVersionId, BigDecimal portionGrams) {
        this.id = id;
        this.planId = planId;
        this.dayIndex = (short) dayIndex;
        this.mealType = mealType;
        replace(dishVersionId, portionGrams);
    }

    public void replace(UUID versionId, BigDecimal grams) {
        dishVersionId = versionId;
        portionGrams = grams.setScale(3, RoundingMode.HALF_UP);
    }

    public UUID id() {
        return id;
    }

    public int dayIndex() {
        return dayIndex;
    }

    public MealType mealType() {
        return mealType;
    }

    public UUID dishVersionId() {
        return dishVersionId;
    }

    public BigDecimal portionGrams() {
        return portionGrams;
    }
}
