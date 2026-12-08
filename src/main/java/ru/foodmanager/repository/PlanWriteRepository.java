package ru.foodmanager.repository;

import jakarta.persistence.EntityManager;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import ru.foodmanager.model.MealPlanItemEntity;

import java.util.UUID;

@Repository
public class PlanWriteRepository {
    private final JdbcClient jdbc;
    private final EntityManager entities;

    PlanWriteRepository(JdbcClient jdbc, EntityManager entities) {
        this.jdbc = jdbc;
        this.entities = entities;
    }

    public boolean lockUser(UUID user) {
        return jdbc.sql("SELECT user_id FROM user_profiles WHERE user_id=:id FOR UPDATE")
                .param("id", user).query(UUID.class).optional().isPresent();
    }

    public void insertItem(MealPlanItemEntity item) {
        entities.persist(item);
    }

    public void flush() {
        entities.flush();
    }
}
