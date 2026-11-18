package ru.foodmanager.identity;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.foodmanager.api.ApiException;

import java.util.Locale;
import java.util.UUID;

@Service
public class AccountService {
    private final JdbcClient jdbc;
    private final PasswordEncoder passwords;
    private final String dummyHash;

    public AccountService(JdbcClient jdbc, PasswordEncoder passwords) {
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    static String normalize(String login) {
        return login.toLowerCase(Locale.ROOT);
    }

    @Transactional
    public UUID register(String login, String password) {
        UUID id = UUID.randomUUID();
        try {
            jdbc.sql("INSERT INTO users(id,login,password_hash) VALUES (:id,:login,:hash)")
                    .param("id", id).param("login", normalize(login)).param("hash", passwords.encode(password)).update();
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "LOGIN_TAKEN", "Этот логин уже занят");
        }
        jdbc.sql("INSERT INTO user_profiles(user_id) VALUES (:id)").param("id", id).update();
        return id;
    }

    // Release the JDBC connection before CPU-intensive Argon2 verification.
    // Keeping a read transaction here can exhaust a small pool during simultaneous logins.
    public Account authenticate(String login, String password) {
        var credentials = jdbc.sql("SELECT id,password_hash FROM users WHERE login=:login")
                .param("login", normalize(login)).query((rs, row) -> new Credentials(rs.getObject("id", UUID.class), rs.getString("password_hash"))).optional();
        boolean valid = passwords.matches(password, credentials.map(Credentials::hash).orElse(dummyHash));
        if (!valid || credentials.isEmpty())
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Неверный логин или пароль");
        return get(credentials.get().id());
    }

    public Account get(UUID id) {
        return jdbc.sql("SELECT user_id,name,onboarding_completed FROM user_profiles WHERE user_id=:id")
                .param("id", id).query((rs, row) -> new Account(rs.getObject("user_id", UUID.class), rs.getString("name"), rs.getBoolean("onboarding_completed")))
                .optional().orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Войдите в аккаунт"));
    }

    @Transactional
    public void delete(UUID user, String currentPassword) {
        String hash = jdbc.sql("SELECT password_hash FROM users WHERE id=:id FOR UPDATE")
                .param("id", user).query(String.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Войдите в аккаунт"));
        if (!passwords.matches(currentPassword, hash)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Неверный пароль");
        }
        jdbc.sql("DELETE FROM spring_session WHERE principal_name=:principal").param("principal", user.toString()).update();
        jdbc.sql("DELETE FROM users WHERE id=:id").param("id", user).update();
    }

    public String role(UUID user) {
        return jdbc.sql("SELECT role FROM users WHERE id=:id").param("id", user).query(String.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Войдите в аккаунт"));
    }

    public record Account(UUID id, String name, boolean onboardingCompleted) {
    }

    private record Credentials(UUID id, String hash) {
    }
}
