package ru.foodmanager.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Repository
public class ReactionRepository {
    private final JdbcClient jdbc;
    private final ReactionJpaRepository entities;

    ReactionRepository(JdbcClient jdbc, ReactionJpaRepository entities) {
        this.jdbc = jdbc;
        this.entities = entities;
    }

    public Decisions decisions(UUID user) {
        var reactions = new HashMap<UUID, String>();
        var reactionTimes = new HashMap<UUID, Instant>();
        var favoriteTimes = new HashMap<UUID, Instant>();
        for (var row : entities.reactions(user)) {
            reactions.put(row.getDishId(), row.getReaction());
            reactionTimes.put(row.getDishId(), row.getUpdatedAt());
        }
        for (var row : entities.favorites(user)) favoriteTimes.put(row.getDishId(), row.getCreatedAt());
        return new Decisions(reactions, favoriteTimes.keySet(), reactionTimes, favoriteTimes);
    }

    public void lockAccount(UUID user) {
        jdbc.sql("SELECT user_id FROM user_profiles WHERE user_id=:user FOR UPDATE").param("user", user).query(UUID.class).single();
    }

    public int insertIfAbsent(UUID user, UUID dish, String reaction) {
        return jdbc.sql("""
                INSERT INTO user_dish_reactions(user_id,dish_id,reaction) VALUES (:user,:dish,:reaction)
                ON CONFLICT (user_id,dish_id) DO NOTHING
                """).param("user", user).param("dish", dish).param("reaction", reaction).update();
    }

    public int write(UUID user, UUID dish, String reaction) {
        return jdbc.sql("""
                INSERT INTO user_dish_reactions(user_id,dish_id,reaction) VALUES (:user,:dish,:reaction)
                ON CONFLICT (user_id,dish_id) DO UPDATE SET reaction=excluded.reaction,updated_at=now()
                WHERE user_dish_reactions.reaction IS DISTINCT FROM excluded.reaction
                """).param("user", user).param("dish", dish).param("reaction", reaction).update();
    }

    public int remove(UUID user, UUID dish) {
        return jdbc.sql("DELETE FROM user_dish_reactions WHERE user_id=:user AND dish_id=:dish")
                .param("user", user).param("dish", dish).update();
    }

    public int resetWeeklyHistory() {
        return jdbc.sql("""
                WITH cleared AS (
                    DELETE FROM user_dish_reactions
                    RETURNING user_id
                )
                UPDATE user_profiles
                SET discovery_revision = discovery_revision + 1
                WHERE user_id IN (SELECT DISTINCT user_id FROM cleared)
                """).update();
    }

    public int addFavorite(UUID user, UUID dish) {
        return jdbc.sql("INSERT INTO favorites(user_id,dish_id) VALUES (:user,:dish) ON CONFLICT DO NOTHING")
                .param("user", user).param("dish", dish).update();
    }

    public int removeFavorite(UUID user, UUID dish) {
        return jdbc.sql("DELETE FROM favorites WHERE user_id=:user AND dish_id=:dish")
                .param("user", user).param("dish", dish).update();
    }

    public void incrementRevision(UUID user) {
        jdbc.sql("UPDATE user_profiles SET discovery_revision=discovery_revision+1 WHERE user_id=:user").param("user", user).update();
    }

    public record Decisions(Map<UUID, String> reactions, Set<UUID> favorites, Map<UUID, Instant> reactionTimes,
                            Map<UUID, Instant> favoriteTimes) {
    }
}
