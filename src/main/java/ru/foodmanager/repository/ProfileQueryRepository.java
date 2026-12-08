package ru.foodmanager.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import ru.foodmanager.dto.ProfileOption;

import java.util.*;
@Repository
public class ProfileQueryRepository {
    private final JdbcClient jdbc;
    ProfileQueryRepository(JdbcClient jdbc) { this.jdbc = jdbc; }
    public long affectedPlans(UUID user, Set<UUID> ingredientChanges, Set<UUID> allergenChanges) {
        return jdbc.sql("""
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
    }
    public void lock(UUID user) {
        jdbc.sql("SELECT user_id FROM user_profiles WHERE user_id=:id FOR UPDATE").param("id", user).query(UUID.class).single();
    }
    public long countKnown(String table, Set<UUID> values) {
        if (!Set.of("allergens", "ingredients", "tags").contains(table)) throw new IllegalArgumentException("Unknown reference table");
        return jdbc.sql("SELECT count(*) FROM " + table + " WHERE id IN (:ids)").param("ids", values).query(Long.class).single();
    }
    public Map<String, List<ProfileOption>> options(UUID user) {
        return Map.of(
                "allergenIds", jdbc.sql("SELECT id, name FROM allergens ORDER BY name, id").query(ProfileOption.class).list(),
                "preferenceTagIds", jdbc.sql("SELECT id, name FROM tags ORDER BY name, id").query(ProfileOption.class).list(),
                "excludedIngredientIds", jdbc.sql("""
                        SELECT id, name FROM ingredients
                        WHERE active OR id IN (SELECT ingredient_id FROM user_excluded_ingredients WHERE user_id=:id)
                        ORDER BY name, id
                        """).param("id", user).query(ProfileOption.class).list());
    }
}
