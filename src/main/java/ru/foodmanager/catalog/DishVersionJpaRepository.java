package ru.foodmanager.catalog;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.UUID;

interface DishVersionJpaRepository extends JpaRepository<DishVersionEntity, UUID> {
    @Modifying
    @Query("update DishVersionEntity v set v.state = 'RETIRED' where v.dishId = :id and v.state = 'PUBLISHED'")
    void retirePublished(@Param("id") UUID dishId);

    @Modifying
    @Query("update DishVersionEntity v set v.state = 'PUBLISHED', v.publishedAt = :at where v.id = :id and v.state = 'DRAFT'")
    int publish(@Param("id") UUID id, @Param("at") Instant at);
}
