package ru.foodmanager.model;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "favorites")
public class FavoriteEntity {
    @EmbeddedId
    private UserDishKey id;
    private Instant createdAt;

    protected FavoriteEntity() {}
}
