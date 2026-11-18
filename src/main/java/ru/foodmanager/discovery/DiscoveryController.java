package ru.foodmanager.discovery;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class DiscoveryController {
    private final DiscoveryService service;

    public DiscoveryController(DiscoveryService service) {
        this.service = service;
    }

    private UUID user(Principal p) {
        return UUID.fromString(p.getName());
    }

    @GetMapping("/dishes/feed")
    Object feed(Principal p, @RequestParam(required = false) String cursor, @RequestParam(defaultValue = "20") int limit) {
        return service.list(user(p), "feed", null, cursor, limit);
    }

    @GetMapping("/dishes/{id}")
    Object dish(Principal p, @PathVariable UUID id) {
        return service.detail(user(p), id);
    }

    @PutMapping("/dishes/{id}/reaction")
    Object react(Principal p, @PathVariable UUID id, @Valid @RequestBody Reaction body) {
        return service.react(user(p), id, body.reaction(), null);
    }

    @DeleteMapping("/dishes/{id}/reaction")
    ResponseEntity<Void> undo(Principal p, @PathVariable UUID id) {
        service.react(user(p), id, null, null);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me/reactions")
    Object history(Principal p, @RequestParam(required = false) String reaction, @RequestParam(required = false) String cursor, @RequestParam(defaultValue = "20") int limit) {
        return service.list(user(p), "history", reaction, cursor, limit);
    }

    @GetMapping("/favorites")
    Object favorites(Principal p, @RequestParam(required = false) String cursor, @RequestParam(defaultValue = "20") int limit) {
        return service.list(user(p), "favorites", null, cursor, limit);
    }

    @PutMapping("/favorites/{id}")
    Object favorite(Principal p, @PathVariable UUID id) {
        return service.react(user(p), id, null, true);
    }

    @DeleteMapping("/favorites/{id}")
    ResponseEntity<Void> unfavorite(Principal p, @PathVariable UUID id) {
        service.react(user(p), id, null, false);
        return ResponseEntity.noContent().build();
    }

    public record Reaction(@NotNull @Pattern(regexp = "LIKE|SKIP") String reaction) {
    }
}
