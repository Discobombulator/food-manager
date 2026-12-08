package ru.foodmanager.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.foodmanager.model.UserProfileEntity;

import java.util.Optional;
import java.util.UUID;

public interface UserProfileRepository extends JpaRepository<UserProfileEntity, UUID> {
    @Modifying
    @Query(value = "INSERT INTO user_profiles(user_id) VALUES (:id) ON CONFLICT (user_id) DO NOTHING", nativeQuery = true)
    void ensureProfile(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from UserProfileEntity p where p.userId = :id")
    Optional<UserProfileEntity> findForUpdate(@Param("id") UUID id);

    @Query(value = "SELECT user_id AS id, name, onboarding_completed AS \"onboardingCompleted\" FROM user_profiles WHERE user_id=:id",
            nativeQuery = true)
    Optional<AccountDetails> accountDetails(@Param("id") UUID id);

    interface AccountDetails {
        UUID getId();
        String getName();
        boolean getOnboardingCompleted();
    }

}
