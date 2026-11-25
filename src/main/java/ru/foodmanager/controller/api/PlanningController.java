package ru.foodmanager.controller.api;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import ru.foodmanager.security.AttemptLimiter;
import ru.foodmanager.service.PlanningService;

import java.math.BigDecimal;
import java.net.URI;
import java.security.Principal;
import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/meal-plans")
public class PlanningController {
    private final PlanningService plans;
    private final AttemptLimiter limiter;
    private final MeterRegistry metrics;

    public PlanningController(PlanningService plans, AttemptLimiter limiter, MeterRegistry metrics) {
        this.plans = plans;
        this.limiter = limiter;
        this.metrics = metrics;
    }

    private UUID user(Principal p) {
        return UUID.fromString(p.getName());
    }

    @GetMapping("/eligibility")
    Object readiness(Principal p) {
        return plans.readiness(user(p));
    }

    @PostMapping("/generate")
    ResponseEntity<PlanningService.View> generate(Principal p, @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody Generate body) {
        var sample = Timer.start(metrics);
        try {
            limiter.generation(user(p));
            var result = plans.generate(user(p), body.startDate(), body.daysCount(), key);
            metrics.counter("food_manager.generation", "outcome", result.reused() ? "reused" : "created").increment();
            return ResponseEntity.status(result.reused() ? 200 : 201).location(URI.create("/api/v1/meal-plans/" + result.view().plan().id())).body(result.view());
        } catch (RuntimeException e) {
            metrics.counter("food_manager.generation", "outcome", "failed").increment();
            throw e;
        } finally {
            sample.stop(metrics.timer("food_manager.generation.duration"));
        }
    }

    @GetMapping
    Object list(Principal p, @RequestParam(required = false) String cursor, @RequestParam(defaultValue = "20") int limit) {
        return plans.list(user(p), cursor, limit);
    }

    @GetMapping("/{id}")
    Object read(Principal p, @PathVariable UUID id) {
        return plans.read(user(p), id);
    }

    @PostMapping("/{id}/save")
    Object save(Principal p, @PathVariable UUID id, @Valid @RequestBody Revision body) {
        return plans.save(user(p), id, body.expectedRevision());
    }

    @GetMapping("/{id}/items/{item}/alternatives")
    Object alternatives(Principal p, @PathVariable UUID id, @PathVariable UUID item, @RequestParam(required = false) String cursor, @RequestParam(defaultValue = "20") int limit) {
        return plans.alternatives(user(p), id, item, cursor, limit);
    }

    @PatchMapping("/{id}/items/{item}")
    Object patch(Principal p, @PathVariable UUID id, @PathVariable UUID item, @Valid @RequestBody Patch body) {
        return plans.patch(user(p), id, item, body.expectedRevision(), body.portionGrams(), body.dishId());
    }

    @GetMapping("/{id}/shopping-list")
    Object shopping(Principal p, @PathVariable UUID id) {
        return plans.shopping(user(p), id);
    }

    @GetMapping("/{id}/items/{item}/recipe")
    Object recipe(Principal p, @PathVariable UUID id, @PathVariable UUID item) {
        return plans.recipe(user(p), id, item);
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(Principal p, @PathVariable UUID id, @RequestParam long expectedRevision) {
        plans.delete(user(p), id, expectedRevision);
        return ResponseEntity.noContent().build();
    }

    public record Generate(@NotNull LocalDate startDate, @Min(1) @Max(7) int daysCount) {
    }

    public record Revision(@Min(1) long expectedRevision) {
    }

    public record Patch(@Min(1) long expectedRevision,
                        @DecimalMin("1") @DecimalMax("2000") @Digits(integer = 4, fraction = 3) BigDecimal portionGrams,
                        UUID dishId) {
    }
}
