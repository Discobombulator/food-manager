package ru.foodmanager.planning;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface MealPlanRepository extends JpaRepository<MealPlanEntity, UUID> {
    Optional<MealPlanEntity> findByIdAndUserId(UUID id, UUID userId);

    Optional<MealPlanEntity> findByUserIdAndRequestKey(UUID userId, UUID requestKey);

    List<MealPlanEntity> findAllByUserIdOrderByCreatedAtDescIdDesc(UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from MealPlanEntity p where p.id = :id and p.userId = :user")
    Optional<MealPlanEntity> findOwnedForUpdate(@Param("id") UUID id, @Param("user") UUID user);
}
