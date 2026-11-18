package ru.foodmanager.identity;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AccountService accounts;
    private final SecurityContextRepository contexts;
    private final CsrfTokenRepository tokens;
    private final AttemptLimiter limiter;

    public AuthController(AccountService accounts, SecurityContextRepository contexts, CsrfTokenRepository tokens, AttemptLimiter limiter) {
        this.accounts = accounts;
        this.contexts = contexts;
        this.tokens = tokens;
        this.limiter = limiter;
    }

    @GetMapping("/csrf")
    Csrf csrf(CsrfToken token) {
        return new Csrf(token.getToken(), token.getHeaderName());
    }

    @PostMapping("/register")
    ResponseEntity<Map<String, UUID>> register(@Valid @RequestBody Credentials credentials, HttpServletRequest request) {
        limiter.registration(request.getRemoteAddr());
        UUID id = accounts.register(credentials.login(), credentials.password());
        return ResponseEntity.created(URI.create("/api/v1/me")).body(Map.of("id", id));
    }

    @PostMapping("/login")
    AccountService.Account login(@Valid @RequestBody Credentials credentials,
                                 HttpServletRequest request, HttpServletResponse response) {
        var permit = limiter.beginLogin(credentials.login(), request.getRemoteAddr());
        AccountService.Account account;
        boolean failed = false;
        try {
            account = accounts.authenticate(credentials.login(), credentials.password());
        } catch (ru.foodmanager.api.ApiException e) {
            failed = e.code().equals("INVALID_CREDENTIALS");
            throw e;
        } finally {
            limiter.finishLogin(permit, failed);
        }
        request.getSession(true);
        request.changeSessionId();
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(account.id().toString(), null,
                List.of(new SimpleGrantedAuthority("ROLE_" + accounts.role(account.id())))));
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
        tokens.saveToken(null, request, response);
        return account;
    }

    public record Credentials(
            @NotNull(message = "Укажите логин") @Pattern(regexp = "[a-zA-Z0-9_]{3,32}", message = "Логин: 3–32 латинских буквы, цифры или _") String login,
            @NotNull(message = "Укажите пароль") @Size(min = 12, max = 128, message = "Пароль должен содержать от 12 до 128 символов") String password) {
    }

    public record Csrf(String csrfToken, String headerName) {
    }
}
