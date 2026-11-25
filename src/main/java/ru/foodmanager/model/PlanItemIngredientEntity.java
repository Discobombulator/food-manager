package ru.foodmanager.model;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "plan_item_ingredients")
public class PlanItemIngredientEntity {
    @EmbeddedId
    private Key id;
    private String ingredientName;
    @Column(columnDefinition = "positive_mass")
    private BigDecimal requiredGrams;
    @Column(name = "price_100g", columnDefinition = "money_amount")
    private BigDecimal price100g;
    private Instant priceEffectiveAt;
    private String priceSource;

    protected PlanItemIngredientEntity() {}

    @Embeddable
    public record Key(UUID itemId, UUID ingredientId) implements Serializable {}
}
