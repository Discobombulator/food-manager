package ru.foodmanager.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.foodmanager.model.MealPlanItemEntity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MealPlanItemRepository extends JpaRepository<MealPlanItemEntity, UUID> {
    Optional<MealPlanItemEntity> findByIdAndPlanId(UUID id, UUID planId);

    @Query(value = """
            SELECT i.* FROM meal_plan_items i JOIN meal_types m ON m.code=i.meal_type
            WHERE i.plan_id=:plan ORDER BY i.day_index,m.sort_order
            """, nativeQuery = true)
    List<MealPlanItemEntity> findOrdered(@Param("plan") UUID planId);
}
