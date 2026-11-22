package ru.foodmanager.discovery;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import ru.foodmanager.identity.AttemptLimiter;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class DiscoveryController {
    private final DiscoveryService service;
    private final GuestImportService imports;
    private final boolean guestDiscoveryEnabled;
    private final AttemptLimiter limiter;

    public DiscoveryController(DiscoveryService service, GuestImportService imports, AttemptLimiter limiter,
                               @Value("${discovery.guest-discovery-enabled:true}") boolean guestDiscoveryEnabled) {
        this.service = service;
        this.imports = imports;
        this.limiter = limiter;
        this.guestDiscoveryEnabled = guestDiscoveryEnabled;
    }

    @PostMapping("/me/discovery/import-guest")
    Object importGuest(Principal principal, @Valid @RequestBody GuestImportService.Request request) {
        return imports.transfer(user(principal), request);
    }

    private UUID user(Principal p) {
        return UUID.fromString(p.getName());
    }

    @PostMapping("/discovery/feed")
    Object discoveryFeed(Principal principal, @Valid @RequestBody FeedRequest request, HttpServletRequest servletRequest) {
        if (principal != null)
            return service.accountFeed(user(principal), request.cursor(), request.limit(), request.lastDisplayedType());
        requireGuestDiscovery();
        limiter.guestFeed(servletRequest.getRemoteAddr());
        if (request.seed() == null || !request.seed().matches("[0-9a-f]{32}") || request.guestExpiresAt() == null)
            throw new IllegalArgumentException("Invalid guest feed snapshot");
        return service.guestPage(request.seed(), request.guestExpiresAt(), request.cursor(), request.limit(),
                request.reactions() == null ? List.of() : request.reactions(), request.lastDisplayedType());
    }

    public record FeedRequest(String seed, Long guestExpiresAt, String cursor,
                              @Min(1) @Max(50) int limit,
                              @Size(max = 512) List<GuestImportService.@NotNull @Valid Reaction> reactions,
                              ru.foodmanager.planning.PlanGenerator.MealType lastDisplayedType) {}

    @GetMapping({"/guest/dishes/{id}", "/discovery/dishes/{id}"})
    Object guestRecipe(@PathVariable UUID id, HttpServletRequest request) {
        requireGuestDiscovery();
        limiter.guestRecipe(request.getRemoteAddr());
        return service.guestRecipe(id);
    }

    private void requireGuestDiscovery() {
        if (!guestDiscoveryEnabled)
            throw new ru.foodmanager.api.ApiException(org.springframework.http.HttpStatus.NOT_FOUND,
                    "GUEST_DISCOVERY_DISABLED", "Гостевой подбор отключён. Войдите в аккаунт.");
    }

    @GetMapping("/dishes/feed")
    Object feed(Principal p, @RequestParam(required = false) String cursor, @RequestParam(defaultValue = "20") int limit) {
        return service.accountFeed(user(p), cursor, limit, null);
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
