package ru.foodmanager.profile;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "user_profiles")
class UserProfileEntity {
    @Id
    private UUID userId;
    private String name = "";
    private BigDecimal heightCm;
    private BigDecimal weightKg;
    private boolean onboardingCompleted;
    private long restrictionsRevision = 1;
    private Instant updatedAt = Instant.now();

    @ElementCollection
    @CollectionTable(name = "user_allergens", joinColumns = @JoinColumn(name = "user_id"))
    @Column(name = "allergen_id", nullable = false)
    private Set<UUID> allergens = new HashSet<>();

    @ElementCollection
    @CollectionTable(name = "user_excluded_ingredients", joinColumns = @JoinColumn(name = "user_id"))
    @Column(name = "ingredient_id", nullable = false)
    private Set<UUID> excluded = new HashSet<>();

    @ElementCollection
    @CollectionTable(name = "user_preferences", joinColumns = @JoinColumn(name = "user_id"))
    @Column(name = "tag_id", nullable = false)
    private Set<UUID> preferences = new HashSet<>();

    protected UserProfileEntity() {}

    UserProfileEntity(UUID userId) {
        this.userId = userId;
    }

    void updateDetails(String name, BigDecimal height, BigDecimal weight) {
        this.name = name.strip();
        heightCm = height == null ? null : height.setScale(1, RoundingMode.HALF_UP);
        weightKg = weight == null ? null : weight.setScale(2, RoundingMode.HALF_UP);
        updatedAt = Instant.now();
    }

    void updateSettings(Set<UUID> allergens, Set<UUID> excluded, Set<UUID> preferences, boolean completed) {
        if (!this.allergens.equals(allergens) || !this.excluded.equals(excluded) || !this.preferences.equals(preferences))
            restrictionsRevision++;
        replace(this.allergens, allergens);
        replace(this.excluded, excluded);
        replace(this.preferences, preferences);
        onboardingCompleted = completed;
        updatedAt = Instant.now();
    }

    private static void replace(Set<UUID> current, Set<UUID> replacement) {
        current.retainAll(replacement);
        current.addAll(replacement);
    }

    ProfileService.Profile view() {
        return new ProfileService.Profile(userId, name, decimal(heightCm), decimal(weightKg), onboardingCompleted,
                restrictionsRevision, ordered(allergens), ordered(excluded), ordered(preferences));
    }

    private static List<UUID> ordered(Set<UUID> values) {
        return values.stream().sorted(Comparator.comparing(UUID::toString)).toList();
    }

    private static String decimal(BigDecimal value) {
        return value == null ? null : value.toPlainString();
    }
}
