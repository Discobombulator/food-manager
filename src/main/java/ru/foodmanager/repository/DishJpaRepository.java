package ru.foodmanager.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.foodmanager.model.DishEntity;

import java.util.Optional;
import java.util.UUID;

public interface DishJpaRepository extends JpaRepository<DishEntity, UUID> {
    boolean existsByCode(String code);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select dish from DishEntity dish where dish.id = :id")
    Optional<DishEntity> lockById(@Param("id") UUID id);
}
