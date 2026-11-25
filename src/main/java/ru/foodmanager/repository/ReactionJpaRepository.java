package ru.foodmanager.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.foodmanager.model.FavoriteEntity;
import ru.foodmanager.model.UserDishKey;
import ru.foodmanager.model.UserDishReactionEntity;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface ReactionJpaRepository extends JpaRepository<UserDishReactionEntity, UserDishKey> {
    @Query("""
            select r.id.dishId as dishId, r.reaction as reaction, r.updatedAt as updatedAt
            from UserDishReactionEntity r where r.id.userId = :user
            """)
    List<ReactionRow> reactions(@Param("user") UUID user);

    @Query("""
            select f.id.dishId as dishId, f.createdAt as createdAt
            from FavoriteEntity f where f.id.userId = :user
            """)
    List<FavoriteRow> favorites(@Param("user") UUID user);

    interface ReactionRow {
        UUID getDishId();
        String getReaction();
        Instant getUpdatedAt();
    }

    interface FavoriteRow {
        UUID getDishId();
        Instant getCreatedAt();
    }
}
