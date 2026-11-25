package ru.foodmanager.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.foodmanager.model.UserProfileEntity;

import java.util.UUID;

public interface UserProfileRepository extends JpaRepository<UserProfileEntity, UUID> {}
