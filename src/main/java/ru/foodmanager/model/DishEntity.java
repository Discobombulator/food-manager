package ru.foodmanager.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "dishes")
public class DishEntity {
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

    public DishEntity(UUID id, String code) {
        this.id = id;
        this.code = code;
    }

    public void activate(String primaryFeedType) {
        active = true;
        this.primaryFeedType = primaryFeedType;
    }

    public void deactivate() {
        active = false;
    }

    public UUID id() {
        return id;
    }

    public String code() {
        return code;
    }

    public boolean active() {
        return active;
    }

    public String primaryFeedType() {
        return primaryFeedType;
    }
}
