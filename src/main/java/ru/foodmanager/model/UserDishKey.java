package ru.foodmanager.model;

import jakarta.persistence.Embeddable;

import java.io.Serializable;
import java.util.UUID;

@Embeddable
public record UserDishKey(UUID userId, UUID dishId) implements Serializable {}
