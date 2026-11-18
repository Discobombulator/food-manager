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

    public ProfileService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static Set<UUID> changedIds(List<UUID> previous, Set<UUID> next) {
        var changes = new HashSet<>(previous);
        for (var id : next) if (!changes.add(id)) changes.remove(id);
        return changes;
    }

    private static List<UUID> ids(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        return Arrays.stream((Object[]) rs.getArray(column).getArray()).map(value -> UUID.fromString(value.toString())).toList();
    }

    private static String decimal(BigDecimal value) {
        return value == null ? null : value.toPlainString();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Profile get(UUID user) {
        return jdbc.sql("""
                        SELECT p.*,
                          ARRAY(SELECT allergen_id FROM user_allergens WHERE user_id=p.user_id ORDER BY allergen_id) AS allergen_ids,
                          ARRAY(SELECT ingredient_id FROM user_excluded_ingredients WHERE user_id=p.user_id ORDER BY ingredient_id) AS excluded_ids,
                          ARRAY(SELECT tag_id FROM user_preferences WHERE user_id=p.user_id ORDER BY tag_id) AS preference_ids
                        FROM user_profiles p WHERE p.user_id=:id
                        """).param("id", user)
                .query((rs, row) -> new Profile(user, rs.getString("name"), decimal(rs.getBigDecimal("height_cm")),
                        decimal(rs.getBigDecimal("weight_kg")), rs.getBoolean("onboarding_completed"), rs.getLong("restrictions_revision"),
                        ids(rs, "allergen_ids"), ids(rs, "excluded_ids"), ids(rs, "preference_ids"))).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Войдите в аккаунт"));
    }

    @Transactional
    public Profile update(UUID user, String name, BigDecimal height, BigDecimal weight) {
        lock(user);
        jdbc.sql("UPDATE user_profiles SET name=:name,height_cm=:height,weight_kg=:weight,updated_at=now() WHERE user_id=:id")
                .param("name", name.strip()).param("height", height, java.sql.Types.NUMERIC)
                .param("weight", weight, java.sql.Types.NUMERIC).param("id", user).update();
        return get(user);
    }

    @Transactional
    public SettingsResult settings(UUID user, Set<UUID> allergens, Set<UUID> excluded, Set<UUID> preferences, boolean completed) {
        lock(user);
        var old = get(user);
        if (completed && old.name().isBlank())
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Укажите имя перед завершением анкеты");
        validate("allergens", allergens);
        validate("ingredients", excluded);
        validate("tags", preferences);
        boolean changed = !new HashSet<>(old.allergenIds()).equals(allergens)
                || !new HashSet<>(old.excludedIngredientIds()).equals(excluded)
                || !new HashSet<>(old.preferenceTagIds()).equals(preferences);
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
        replace(user, "user_allergens", "allergen_id", allergens);
        replace(user, "user_excluded_ingredients", "ingredient_id", excluded);
        replace(user, "user_preferences", "tag_id", preferences);
        jdbc.sql("UPDATE user_profiles SET onboarding_completed=:completed, restrictions_revision=restrictions_revision+:increment, updated_at=now() WHERE user_id=:id")
                .param("completed", completed).param("increment", changed ? 1 : 0).param("id", user).update();
        return new SettingsResult(get(user), affected);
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

    private void replace(UUID user, String table, String column, Set<UUID> values) {
        jdbc.sql("DELETE FROM " + table + " WHERE user_id=:id").param("id", user).update();
        for (var value : values)
            jdbc.sql("INSERT INTO " + table + "(user_id," + column + ") VALUES (:id,:value)")
                    .param("id", user).param("value", value).update();
    }

    public record Profile(UUID id, String name, String heightCm, String weightKg, boolean onboardingCompleted,
                          long restrictionsRevision, List<UUID> allergenIds, List<UUID> excludedIngredientIds,
                          List<UUID> preferenceTagIds) {
    }

    public record SettingsResult(@com.fasterxml.jackson.annotation.JsonUnwrapped Profile profile,
                                 long affectedSavedPlans) {
    }
}
