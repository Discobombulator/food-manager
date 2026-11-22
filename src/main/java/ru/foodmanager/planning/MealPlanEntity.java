package ru.foodmanager.planning;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "meal_plans")
class MealPlanEntity {
    @Id
    private UUID id;
    @Column(updatable = false)
    private UUID userId;
    @Column(updatable = false)
    private LocalDate startDate;
    @Column(updatable = false)
    private short daysCount;
    private String state = "DRAFT";
    private long revision = 1;
    private long restrictionsRevision;
    @Column(updatable = false)
    private String algorithmVersion;
    @Column(updatable = false)
    private long seed;
    @Column(updatable = false)
    private UUID requestKey;
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 64, updatable = false)
    private String requestHash;
    @Column(insertable = false, updatable = false)
    private Instant createdAt;
    private Instant updatedAt = Instant.now();

    protected MealPlanEntity() {}

    MealPlanEntity(UUID id, UUID userId, LocalDate startDate, int daysCount, long restrictionsRevision,
                   String algorithmVersion, long seed, UUID requestKey, String requestHash) {
        this.id = id;
        this.userId = userId;
        this.startDate = startDate;
        this.daysCount = (short) daysCount;
        this.restrictionsRevision = restrictionsRevision;
        this.algorithmVersion = algorithmVersion;
        this.seed = seed;
        this.requestKey = requestKey;
        this.requestHash = requestHash;
    }

    UUID id() {
        return id;
    }

    String requestHash() {
        return requestHash;
    }

    void save(long restrictions) {
        state = "SAVED";
        revise(restrictions);
    }

    void revise(long restrictions) {
        revision++;
        restrictionsRevision = restrictions;
        updatedAt = Instant.now();
    }

    PlanningService.Plan view() {
        return new PlanningService.Plan(id, startDate, daysCount, state, revision, restrictionsRevision,
                algorithmVersion, seed);
    }
}
