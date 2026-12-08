package ru.foodmanager.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import ru.foodmanager.exception.ApiException;
import ru.foodmanager.model.UserProfileEntity;
import ru.foodmanager.repository.UserProfileRepository;

import java.util.Locale;
import java.util.UUID;

@Service
public class AccountService {
    private final UserProfileRepository profiles;
    private final TransactionTemplate transactions;
    private final AutentigoClient autentigo;

    public AccountService(UserProfileRepository profiles, TransactionTemplate transactions,
                          AutentigoClient autentigo) {
        this.profiles = profiles;
        this.transactions = transactions;
        this.autentigo = autentigo;
    }

    private static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    public UUID register(String email, String password) {
        return autentigo.register(normalize(email), password);
    }

    public LoginResult authenticate(String email, String password) {
        var credentials = autentigo.verify(normalize(email), password);
        UUID id = credentials.userId();
        return transactions.execute(status -> {
            profiles.ensureProfile(id);
            return new LoginResult(get(id), credentials.accessToken(), credentials.expiresAt());
        });
    }

    public Account get(UUID id) {
        return profiles.accountDetails(id)
                .map(profile -> new Account(profile.getId(), profile.getName(), profile.getOnboardingCompleted()))
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Войдите в аккаунт"));
    }

    public void delete(UUID user, String email, String currentPassword) {
        if (!user.equals(autentigo.verify(normalize(email), currentPassword).userId())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Неверный адрес электронной почты или пароль");
        }
        transactions.executeWithoutResult(status -> {
            UserProfileEntity account = profiles.findForUpdate(user)
                    .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Войдите в аккаунт"));
            profiles.delete(account);
        });
    }

    public record LoginResult(Account account, String accessToken, java.time.Instant expiresAt) {}

    public record Account(UUID id, String name, boolean onboardingCompleted) {
    }

}
