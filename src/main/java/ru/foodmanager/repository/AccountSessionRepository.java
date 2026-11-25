package ru.foodmanager.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public class AccountSessionRepository {
    private final JdbcClient jdbc;

    AccountSessionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void deleteForUser(UUID user) {
        jdbc.sql("DELETE FROM spring_session WHERE principal_name=:principal")
                .param("principal", user.toString()).update();
    }
}
