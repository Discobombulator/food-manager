package ru.foodmanager.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.foodmanager.model.MealAmounts.Snapshot;
import ru.foodmanager.model.PlanItemIngredientEntity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface PlanItemIngredientRepository extends JpaRepository<PlanItemIngredientEntity, PlanItemIngredientEntity.Key> {
    @Query("""
            select s.id.ingredientId as ingredientId, s.ingredientName as name, s.requiredGrams as grams,
                   s.price100g as price, s.priceEffectiveAt as effectiveAt, s.priceSource as source
            from PlanItemIngredientEntity s where s.id.itemId = :item order by s.id.ingredientId
            """)
    List<Row> findForItem(@Param("item") UUID itemId);

    interface Row {
        UUID getIngredientId();
        String getName();
        BigDecimal getGrams();
        BigDecimal getPrice();
        Instant getEffectiveAt();
        String getSource();

        default Snapshot view() {
            return new Snapshot(getIngredientId(), getName(), getGrams(), getPrice(), getEffectiveAt(), getSource());
        }
    }
}
