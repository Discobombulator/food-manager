package ru.foodmanager.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import ru.foodmanager.dto.RecipeAllergen;

import java.util.*;
@Repository
public class DiscoveryQueryRepository {
    private final JdbcClient jdbc;
    DiscoveryQueryRepository(JdbcClient jdbc) { this.jdbc = jdbc; }
    public List<RecipeAllergen> allergens(List<UUID> ingredients) {
        return jdbc.sql("""
                SELECT a.name, CASE WHEN bool_or(ia.presence='CONTAINS')
                       THEN 'CONTAINS' ELSE 'MAY_CONTAIN' END AS presence
                FROM ingredient_allergens ia JOIN allergens a ON a.id=ia.allergen_id
                WHERE ia.ingredient_id IN (:ingredients)
                GROUP BY a.id, a.name
                ORDER BY a.name, a.id
                """).param("ingredients", ingredients).query(RecipeAllergen.class).list();
    }
    public List<FeedMetadata> metadata() {
        return jdbc.sql("SELECT id, discovery_key, primary_feed_type FROM dishes WHERE active ORDER BY discovery_key")
                .query((rs, row) -> new FeedMetadata(rs.getObject("id", UUID.class), rs.getLong("discovery_key"),
                        rs.getString("primary_feed_type")))
                .list();
    }
    public long discoveryRevision(UUID user) {
        return jdbc.sql("SELECT discovery_revision FROM user_profiles WHERE user_id=:id").param("id", user).query(Long.class).single();
    }
    public long catalogRevision() {
        return jdbc.sql("SELECT catalog_revision FROM catalog_state WHERE id=1").query(Long.class).single();
    }
    public boolean dishExists(UUID dish) {
        return jdbc.sql("SELECT EXISTS(SELECT 1 FROM dishes WHERE id=:id)").param("id", dish).query(Boolean.class).single();
    }
    public record FeedMetadata(UUID id, long key, String type) {}
}
