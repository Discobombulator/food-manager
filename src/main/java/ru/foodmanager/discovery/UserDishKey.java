package ru.foodmanager.discovery;

import jakarta.persistence.Embeddable;

import java.io.Serializable;
import java.util.UUID;

@Embeddable
record UserDishKey(UUID userId, UUID dishId) implements Serializable {}
