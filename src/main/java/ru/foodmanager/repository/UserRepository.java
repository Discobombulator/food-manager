package ru.foodmanager.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.foodmanager.model.UserEntity;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<UserEntity, UUID> {
    @Modifying
    @Query(value = "INSERT INTO users(id) VALUES (:id) ON CONFLICT (id) DO NOTHING", nativeQuery = true)
    void ensureUser(@Param("id") UUID id);

    @Modifying
    @Query(value = "INSERT INTO user_profiles(user_id) VALUES (:id) ON CONFLICT (user_id) DO NOTHING", nativeQuery = true)
    void ensureProfile(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from UserEntity u where u.id = :id")
    Optional<UserEntity> findForUpdate(@Param("id") UUID id);

    @Query("select u.role from UserEntity u where u.id = :id")
    Optional<String> role(@Param("id") UUID id);

    @Query(value = "SELECT user_id AS id, name, onboarding_completed AS \"onboardingCompleted\" FROM user_profiles WHERE user_id=:id",
            nativeQuery = true)
    Optional<AccountDetails> accountDetails(@Param("id") UUID id);

    interface AccountDetails {
        UUID getId();
        String getName();
        boolean getOnboardingCompleted();
    }

}
