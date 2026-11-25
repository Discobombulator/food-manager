package ru.foodmanager.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "users")
public class UserEntity {
    @Id
    private UUID id;
    @Column(nullable = false, updatable = false)
    private String login;
    @Column(nullable = false)
    private String passwordHash;
    @Column(nullable = false, insertable = false, updatable = false)
    private String role;

    protected UserEntity() {}

    public UserEntity(UUID id, String login, String passwordHash) {
        this.id = id;
        this.login = login;
        this.passwordHash = passwordHash;
    }

    public String passwordHash() {
        return passwordHash;
    }
}
