package ru.foodmanager.profile;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import ru.foodmanager.api.ApiException;

import java.math.BigDecimal;
import java.util.*;

@Service
public class ProfileService {
    private final JdbcClient jdbc;

    private final UserProfileRepository profiles;

    public ProfileService(JdbcClient jdbc, UserProfileRepository profiles) {
        this.jdbc = jdbc;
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
        return profile(user).view();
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
        return profile.view();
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
        long affected = allergenChanges.isEmpty() && ingredientChanges.isEmpty() ? 0 : jdbc.sql("""
                        SELECT count(DISTINCT p.id) FROM meal_plans p
                        JOIN meal_plan_items item ON item.plan_id=p.id
                        JOIN dish_ingredients di ON di.dish_version_id=item.dish_version_id
                        WHERE p.user_id=:user AND p.state='SAVED' AND (
                          di.ingredient_id=ANY(:ingredients) OR EXISTS (
                            SELECT 1 FROM ingredient_allergens a
                            WHERE a.ingredient_id=di.ingredient_id AND a.allergen_id=ANY(:allergens)
                          ))
                        """).param("user", user).param("ingredients", ingredientChanges.toArray(UUID[]::new))
                .param("allergens", allergenChanges.toArray(UUID[]::new)).query(Long.class).single();
        var profile = profile(user);
        profile.updateSettings(allergens, excluded, preferences, completed);
        return new SettingsResult(profile.view(), affected);
    }

    private void lock(UUID user) {
        jdbc.sql("SELECT id FROM users WHERE id=:id FOR UPDATE").param("id", user).query(UUID.class).single();
    }

    private void validate(String table, Set<UUID> values) {
        if (values.isEmpty()) return;
        long count = jdbc.sql("SELECT count(*) FROM " + table + " WHERE id IN (:ids)").param("ids", values).query(Long.class).single();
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
    public Map<String, List<Option>> settingsOptions(UUID user) {
        return Map.of(
                "allergenIds", jdbc.sql("SELECT id, name FROM allergens ORDER BY name, id").query(Option.class).list(),
                "preferenceTagIds", jdbc.sql("SELECT id, name FROM tags ORDER BY name, id").query(Option.class).list(),
                "excludedIngredientIds", jdbc.sql("""
                        SELECT id, name FROM ingredients
                        WHERE active OR id IN (SELECT ingredient_id FROM user_excluded_ingredients WHERE user_id=:id)
                        ORDER BY name, id
                        """).param("id", user).query(Option.class).list());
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

    public record Option(UUID id, String name) {}
}
