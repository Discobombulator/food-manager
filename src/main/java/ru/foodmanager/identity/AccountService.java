package ru.foodmanager.identity;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.foodmanager.api.ApiException;
import ru.foodmanager.profile.ProfileService;

import java.util.Locale;
import java.util.UUID;

@Service
public class AccountService {
    private final JdbcClient jdbc;
    private final UserRepository users;
    private final ProfileService profiles;
    private final PasswordEncoder passwords;
    private final String dummyHash;

    public AccountService(JdbcClient jdbc, UserRepository users, ProfileService profiles, PasswordEncoder passwords) {
        this.jdbc = jdbc;
        this.users = users;
        this.profiles = profiles;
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
            users.saveAndFlush(new UserEntity(id, normalize(login), passwords.encode(password)));
        } catch (DataIntegrityViolationException e) {
            if (!(e.getCause() instanceof org.hibernate.exception.ConstraintViolationException violation)
                    || !"users_login_key".equals(violation.getConstraintName())) throw e;
            throw new ApiException(HttpStatus.CONFLICT, "LOGIN_TAKEN", "Этот логин уже занят");
        }
        profiles.initialize(id);
        return id;
    }

    // Release the JDBC connection before CPU-intensive Argon2 verification.
    // Keeping a read transaction here can exhaust a small pool during simultaneous logins.
    public Account authenticate(String login, String password) {
        var credentials = users.findByLogin(normalize(login));
        boolean valid = passwords.matches(password, credentials.map(UserRepository.Credentials::getPasswordHash).orElse(dummyHash));
        if (!valid || credentials.isEmpty())
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Неверный логин или пароль");
        return get(credentials.get().getId());
    }

    public Account get(UUID id) {
        return jdbc.sql("SELECT user_id,name,onboarding_completed FROM user_profiles WHERE user_id=:id")
                .param("id", id).query((rs, row) -> new Account(rs.getObject("user_id", UUID.class), rs.getString("name"), rs.getBoolean("onboarding_completed")))
                .optional().orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Войдите в аккаунт"));
    }

    @Transactional
    public void delete(UUID user, String currentPassword) {
        UserEntity account = users.findForUpdate(user)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Войдите в аккаунт"));
        if (!passwords.matches(currentPassword, account.passwordHash())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Неверный пароль");
        }
        jdbc.sql("DELETE FROM spring_session WHERE principal_name=:principal").param("principal", user.toString()).update();
        users.delete(account);
    }

    public String role(UUID user) {
        return users.role(user)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Войдите в аккаунт"));
    }

    public record Account(UUID id, String name, boolean onboardingCompleted) {
    }

}
