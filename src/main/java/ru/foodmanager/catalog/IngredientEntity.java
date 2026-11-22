package ru.foodmanager.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ingredients")
class IngredientEntity {
    @Id
    private UUID id;
    @Column(nullable = false, updatable = false)
    private String code;
    @Column(nullable = false)
    private String name;
    @Column(name = "kcal_100g", nullable = false, columnDefinition = "nutrition_amount")
    private BigDecimal kcal;
    @Column(name = "protein_100g", nullable = false, columnDefinition = "nutrition_amount")
    private BigDecimal protein;
    @Column(name = "fat_100g", nullable = false, columnDefinition = "nutrition_amount")
    private BigDecimal fat;
    @Column(name = "carbs_100g", nullable = false, columnDefinition = "nutrition_amount")
    private BigDecimal carbs;
    @Column(nullable = false)
    private String nutritionSource;
    @Column(nullable = false)
    private boolean allergenReviewed;
    @Column(nullable = false)
    private boolean active;
    @Column(nullable = false)
    private Instant updatedAt;

    protected IngredientEntity() {}

    IngredientEntity(UUID id, String code, IngredientAdminService.Fields fields) {
        this.id = id;
        this.code = code;
        update(fields);
    }

    void update(IngredientAdminService.Fields fields) {
        name = fields.name();
        kcal = fields.kcal();
        protein = fields.protein();
        fat = fields.fat();
        carbs = fields.carbs();
        nutritionSource = fields.nutritionSource();
        allergenReviewed = fields.allergenReviewed();
        active = fields.active();
        updatedAt = Instant.now();
    }

    void deactivate() {
        if (active) {
            active = false;
            updatedAt = Instant.now();
        }
    }

    IngredientAdminRepository.Ingredient view() {
        return new IngredientAdminRepository.Ingredient(id, code, name, kcal, protein, fat, carbs,
                nutritionSource, allergenReviewed, active);
    }
}
