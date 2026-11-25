package ru.foodmanager.dto;

import java.util.UUID;

public record DishVersionView(UUID id, int versionNo, String name, String state, long lockVersion) {}
