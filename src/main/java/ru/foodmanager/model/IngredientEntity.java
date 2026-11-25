package ru.foodmanager.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "ingredients")
public class IngredientEntity {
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

    public IngredientEntity(UUID id, String code, Fields fields) {
        this.id = id;
        this.code = code;
        update(fields);
    }

    public void update(Fields fields) {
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

    public void deactivate() {
        if (active) {
            active = false;
            updatedAt = Instant.now();
        }
    }

    public UUID id() {
        return id;
    }

    public String code() {
        return code;
    }

    public String name() {
        return name;
    }

    public BigDecimal kcal() {
        return kcal;
    }

    public BigDecimal protein() {
        return protein;
    }

    public BigDecimal fat() {
        return fat;
    }

    public BigDecimal carbs() {
        return carbs;
    }

    public String nutritionSource() {
        return nutritionSource;
    }

    public boolean allergenReviewed() {
        return allergenReviewed;
    }

    public boolean active() {
        return active;
    }

    public record Fields(String name, BigDecimal kcal, BigDecimal protein, BigDecimal fat, BigDecimal carbs,
                         String nutritionSource, boolean allergenReviewed, boolean active) {}
}
