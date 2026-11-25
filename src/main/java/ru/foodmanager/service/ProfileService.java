package ru.foodmanager.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import ru.foodmanager.dto.ProfileOption;
import ru.foodmanager.exception.ApiException;
import ru.foodmanager.model.UserProfileEntity;
import ru.foodmanager.repository.ProfileQueryRepository;
import ru.foodmanager.repository.UserProfileRepository;

import java.math.BigDecimal;
import java.util.*;

@Service
public class ProfileService {
    private final ProfileQueryRepository queries;

    private final UserProfileRepository profiles;

    public ProfileService(ProfileQueryRepository queries, UserProfileRepository profiles) {
        this.queries = queries;
        this.profiles = profiles;
    }

    private static Set<UUID> changedIds(List<UUID> previous, Set<UUID> next) {
        var changes = new HashSet<>(previous);
        for (var id : next) if (!changes.add(id)) changes.remove(id);
        return changes;
    }

    @Transactional
    public void initialize(UUID user) {
        profiles.save(new UserProfileEntity(user));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Profile get(UUID user) {
        return profileView(profile(user));
    }

    @Transactional(readOnly = true)
    public boolean onboardingCompleted(UUID user) {
        return profile(user).onboardingCompleted();
    }

    private UserProfileEntity profile(UUID user) {
        return profiles.findById(user)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Войдите в аккаунт"));
    }

    @Transactional
    public Profile update(UUID user, String name, BigDecimal height, BigDecimal weight) {
        lock(user);
        var profile = profile(user);
        profile.updateDetails(name, height, weight);
        return profileView(profile);
    }

    @Transactional
    public SettingsResult settings(UUID user, Set<UUID> allergens, Set<UUID> excluded, Set<UUID> preferences, boolean completed) {
        lock(user);
        return applySettings(user, get(user), allergens, excluded, preferences, completed);
    }

    private SettingsResult applySettings(UUID user, Profile old, Set<UUID> allergens, Set<UUID> excluded,
                                         Set<UUID> preferences, boolean completed) {
        if (completed && old.name().isBlank())
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Укажите имя перед завершением анкеты");
        validate("allergens", allergens);
        validate("ingredients", excluded);
        validate("tags", preferences);
        var allergenChanges = changedIds(old.allergenIds(), allergens);
        var ingredientChanges = changedIds(old.excludedIngredientIds(), excluded);
        long affected = allergenChanges.isEmpty() && ingredientChanges.isEmpty() ? 0 : queries.affectedPlans(user, ingredientChanges, allergenChanges);
        var profile = profile(user);
        profile.updateSettings(allergens, excluded, preferences, completed);
        return new SettingsResult(profileView(profile), affected);
    }

    private void lock(UUID user) {
        queries.lock(user);
    }

    private void validate(String table, Set<UUID> values) {
        if (values.isEmpty()) return;
        long count = queries.countKnown(table, values);
        if (count != values.size())
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Неизвестное значение справочника");
    }

    public record Profile(UUID id, String name, String heightCm, String weightKg, boolean onboardingCompleted,
                          long restrictionsRevision, List<UUID> allergenIds, List<UUID> excludedIngredientIds,
                          List<UUID> preferenceTagIds) {
    }

    public record SettingsResult(@com.fasterxml.jackson.annotation.JsonUnwrapped Profile profile,
                                 long affectedSavedPlans) {
    }

    @Transactional(readOnly = true)
    public Map<String, List<ProfileOption>> settingsOptions(UUID user) {
        return queries.options(user);
    }

    @Transactional
    public SettingsResult saveFormSettings(UUID user, Set<UUID> allergens, Set<UUID> excluded, Set<UUID> preferences) {
        validateFormSize(allergens, excluded, preferences);
        lock(user);
        var old = get(user);
        return applySettings(user, old, allergens, excluded, preferences, old.onboardingCompleted());
    }

    @Transactional
    public SettingsResult completeOnboarding(UUID user, String name, BigDecimal height, BigDecimal weight,
                                             Set<UUID> allergens, Set<UUID> excluded, Set<UUID> preferences) {
        validateFormSize(allergens, excluded, preferences);
        lock(user);
        var old = get(user);
        if (old.onboardingCompleted())
            throw new ApiException(HttpStatus.CONFLICT, "ONBOARDING_COMPLETED", "Анкета уже заполнена.");
        profile(user).updateDetails(name, height, weight);
        return applySettings(user, get(user), allergens, excluded, preferences, true);
    }

    private static void validateFormSize(Set<UUID> allergens, Set<UUID> excluded, Set<UUID> preferences) {
        if (allergens.size() > 100 || excluded.size() > 500 || preferences.size() > 100)
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Слишком много выбранных значений");
    }



    private static Profile profileView(UserProfileEntity entity) {
        return new Profile(entity.userId(), entity.name(), decimal(entity.heightCm()), decimal(entity.weightKg()), entity.onboardingCompleted(),
                entity.restrictionsRevision(), ordered(entity.allergens()), ordered(entity.excluded()), ordered(entity.preferences()));
    }

    private static List<UUID> ordered(Set<UUID> values) {
        return values.stream().sorted(Comparator.comparing(UUID::toString)).toList();
    }

    private static String decimal(BigDecimal value) {
        return value == null ? null : value.toPlainString();
    }
}
