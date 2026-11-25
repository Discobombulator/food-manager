package ru.foodmanager.controller.api;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Loopback-only container probe. SecurityConfiguration denies this path to every other caller.
 */
@RestController
@ConditionalOnProperty(name = "health.internal.probes", havingValue = "true")
public class InternalReadinessController {
    private final ApplicationAvailability availability;
    private final JdbcTemplate jdbc;

    public InternalReadinessController(ApplicationAvailability availability, JdbcTemplate jdbc) {
        this.availability = availability;
        this.jdbc = jdbc;
    }

    @GetMapping("/internal/ready")
    public ResponseEntity<Map<String, String>> ready() {
        boolean up = false;
        if (availability.getReadinessState() == ReadinessState.ACCEPTING_TRAFFIC) {
            try {
                up = Integer.valueOf(1).equals(jdbc.queryForObject("SELECT 1", Integer.class));
            } catch (RuntimeException ignored) { /* Probe replies never expose database diagnostics. */ }
        }
        return ResponseEntity.status(up ? 200 : 503).body(Map.of("status", up ? "UP" : "DOWN"));
    }
}
