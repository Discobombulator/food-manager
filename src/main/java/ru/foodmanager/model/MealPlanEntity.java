package ru.foodmanager.model;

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
public class MealPlanEntity {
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

    public MealPlanEntity(UUID id, UUID userId, LocalDate startDate, int daysCount, long restrictionsRevision,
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

    public UUID id() {
        return id;
    }

    public String requestHash() {
        return requestHash;
    }

    public void save(long restrictions) {
        state = "SAVED";
        revise(restrictions);
    }

    public void revise(long restrictions) {
        revision++;
        restrictionsRevision = restrictions;
        updatedAt = Instant.now();
    }

    public LocalDate startDate() {
        return startDate;
    }

    public int daysCount() {
        return daysCount;
    }

    public String state() {
        return state;
    }

    public long revision() {
        return revision;
    }

    public long restrictionsRevision() {
        return restrictionsRevision;
    }

    public String algorithmVersion() {
        return algorithmVersion;
    }

    public long seed() {
        return seed;
    }
}
