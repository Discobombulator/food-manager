package ru.foodmanager.model;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "user_dish_reactions")
public class UserDishReactionEntity {
    @EmbeddedId
    private UserDishKey id;
    private String reaction;
    private Instant updatedAt;

    protected UserDishReactionEntity() {}
}
