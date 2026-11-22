package ru.foodmanager.discovery;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "favorites")
class FavoriteEntity {
    @EmbeddedId
    private UserDishKey id;
    private Instant createdAt;

    protected FavoriteEntity() {}
}
