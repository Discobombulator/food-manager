package ru.foodmanager.catalog;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

interface IngredientJpaRepository extends JpaRepository<IngredientEntity, UUID> {
    boolean existsByCode(String code);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select ingredient from IngredientEntity ingredient where ingredient.id = :id")
    Optional<IngredientEntity> findForUpdate(@Param("id") UUID id);
}
