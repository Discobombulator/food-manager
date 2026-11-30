package ru.foodmanager.controller.api;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import ru.foodmanager.service.AccountService;
import ru.foodmanager.service.ProfileService;

import java.math.BigDecimal;
import java.security.Principal;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/me")
public class ProfileController {
    private final ProfileService profiles;
    private final AccountService accounts;

    public ProfileController(ProfileService profiles, AccountService accounts) {
        this.profiles = profiles;
        this.accounts = accounts;
    }

    @GetMapping
    ProfileService.Profile get(Principal principal) {
        return profiles.get(UUID.fromString(principal.getName()));
    }

    @PutMapping("/profile")
    ProfileService.Profile update(Principal p, @Valid @RequestBody Details details) {
        return profiles.update(UUID.fromString(p.getName()), details.name(), details.heightCm(), details.weightKg());
    }

    @PutMapping("/food-settings")
    ProfileService.SettingsResult settings(Principal p, @Valid @RequestBody Settings s) {
        return profiles.settings(UUID.fromString(p.getName()), s.allergenIds(), s.excludedIngredientIds(), s.preferenceTagIds(), s.onboardingCompleted());
    }

    @DeleteMapping
    ResponseEntity<Void> delete(Principal p, @Valid @RequestBody DeleteAccount body, HttpServletRequest request) {
        accounts.delete(UUID.fromString(p.getName()), body.email(), body.currentPassword());
        var session = request.getSession(false);
        if (session != null) session.invalidate();
        SecurityContextHolder.clearContext();
        return ResponseEntity.noContent().build();
    }

    public record Details(
            @NotBlank(message = "Укажите имя") @Size(max = 80, message = "Имя — не более 80 символов") String name,
            @DecimalMin(value = "50", message = "Рост: от 50 до 260 см") @DecimalMax(value = "260", message = "Рост: от 50 до 260 см") @Digits(integer = 3, fraction = 1, message = "Рост: не более одного знака после запятой") BigDecimal heightCm,
            @DecimalMin(value = "10", message = "Вес: от 10 до 500 кг") @DecimalMax(value = "500", message = "Вес: от 10 до 500 кг") @Digits(integer = 3, fraction = 2, message = "Вес: не более двух знаков после запятой") BigDecimal weightKg) {
    }

    public record Settings(@NotNull @Size(max = 100) Set<@NotNull UUID> allergenIds,
                           @NotNull @Size(max = 500) Set<@NotNull UUID> excludedIngredientIds,
                           @NotNull @Size(max = 100) Set<@NotNull UUID> preferenceTagIds,
                           @NotNull Boolean onboardingCompleted) {
    }

    public record DeleteAccount(@NotBlank @Email @Size(max = 254) String email, @NotNull @Size(min = 12, max = 128) String currentPassword) {
    }
}
