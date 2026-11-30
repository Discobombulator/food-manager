package ru.foodmanager.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import ru.foodmanager.exception.ApiException;
import ru.foodmanager.model.UserEntity;
import ru.foodmanager.repository.AccountSessionRepository;
import ru.foodmanager.repository.UserRepository;

import java.util.Locale;
import java.util.UUID;

@Service
public class AccountService {
    private final AccountSessionRepository sessions;
    private final UserRepository users;
    private final TransactionTemplate transactions;
    private final AutentigoClient autentigo;

    public AccountService(AccountSessionRepository sessions, UserRepository users, TransactionTemplate transactions,
                          AutentigoClient autentigo) {
        this.sessions = sessions;
        this.users = users;
        this.transactions = transactions;
        this.autentigo = autentigo;
    }

    private static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    public UUID register(String email, String password) {
        return autentigo.register(normalize(email), password);
    }

    public Account authenticate(String email, String password) {
        UUID id = autentigo.verify(normalize(email), password);
        return transactions.execute(status -> {
            users.ensureUser(id);
            users.ensureProfile(id);
            return get(id);
        });
    }

    public Account get(UUID id) {
        return users.accountDetails(id)
                .map(profile -> new Account(profile.getId(), profile.getName(), profile.getOnboardingCompleted()))
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Войдите в аккаунт"));
    }

    public void delete(UUID user, String email, String currentPassword) {
        if (!user.equals(autentigo.verify(normalize(email), currentPassword))) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Неверный адрес электронной почты или пароль");
        }
        transactions.executeWithoutResult(status -> {
            UserEntity account = users.findForUpdate(user)
                    .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Войдите в аккаунт"));
            sessions.deleteForUser(user);
            users.delete(account);
        });
    }

    public String role(UUID user) {
        return users.role(user)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Войдите в аккаунт"));
    }

    public record Account(UUID id, String name, boolean onboardingCompleted) {
    }

}
