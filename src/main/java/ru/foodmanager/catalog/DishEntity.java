package ru.foodmanager.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "dishes")
class DishEntity {
    @Id
    private UUID id;
    @Column(nullable = false, updatable = false)
    private String code;
    @Column(nullable = false)
    private boolean active;
    private String primaryFeedType;
    @Column(nullable = false, insertable = false, updatable = false)
    private Long discoveryKey;

    protected DishEntity() {}

    DishEntity(UUID id, String code) {
        this.id = id;
        this.code = code;
    }

    void activate(String primaryFeedType) {
        active = true;
        this.primaryFeedType = primaryFeedType;
    }

    void deactivate() {
        active = false;
    }

    DishAdminRepository.Dish view() {
        return new DishAdminRepository.Dish(id, code, active, primaryFeedType);
    }
}
