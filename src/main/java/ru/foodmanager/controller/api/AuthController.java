package ru.foodmanager.controller.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import ru.foodmanager.security.AttemptLimiter;
import ru.foodmanager.security.AutentigoTokenCookie;
import ru.foodmanager.service.AccountService;
import ru.foodmanager.service.ProfileService;

import java.net.URI;
import java.security.Principal;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AccountService accounts;
    private final ProfileService profiles;
    private final AttemptLimiter limiter;
    private final AutentigoTokenCookie authCookie;

    public AuthController(AccountService accounts, ProfileService profiles,
                          AttemptLimiter limiter, AutentigoTokenCookie authCookie) {
        this.accounts = accounts;
        this.profiles = profiles;
        this.limiter = limiter;
        this.authCookie = authCookie;
    }

    @GetMapping("/status")
    SessionStatus status(Principal principal) {
        return principal == null
                ? new SessionStatus("GUEST", null)
                : new SessionStatus("USER", profiles.onboardingCompleted(UUID.fromString(principal.getName())));
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record SessionStatus(String mode, Boolean onboardingCompleted) {}

    @GetMapping("/csrf")
    Csrf csrf(CsrfToken token) {
        return new Csrf(token.getToken(), token.getHeaderName());
    }

    @PostMapping("/register")
    ResponseEntity<Map<String, UUID>> register(@Valid @RequestBody Credentials credentials, HttpServletRequest request) {
        limiter.registration(request.getRemoteAddr());
        UUID id = accounts.register(credentials.email(), credentials.password());
        return ResponseEntity.created(URI.create("/api/v1/me")).body(Map.of("id", id));
    }

    @PostMapping("/login")
    AccountService.Account login(@Valid @RequestBody Credentials credentials,
                                 HttpServletRequest request, HttpServletResponse response) {
        var permit = limiter.beginLogin(credentials.email(), request.getRemoteAddr());
        AccountService.LoginResult login;
        boolean failed = false;
        try {
            login = accounts.authenticate(credentials.email(), credentials.password());
        } catch (ru.foodmanager.exception.ApiException e) {
            failed = e.code().equals("INVALID_CREDENTIALS");
            throw e;
        } finally {
            limiter.finishLogin(permit, failed);
        }
        authCookie.write(response, login.accessToken(), login.expiresAt());
        return login.account();
    }

    public record Credentials(
            @NotBlank(message = "Укажите адрес электронной почты") @Email(message = "Укажите корректный адрес электронной почты") @Size(max = 254) String email,
            @NotNull(message = "Укажите пароль") @Size(min = 12, max = 128, message = "Пароль должен содержать от 12 до 128 символов") String password) {
    }

    public record Csrf(String csrfToken, String headerName) {
    }
}
