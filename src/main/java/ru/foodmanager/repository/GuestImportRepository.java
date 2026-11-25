package ru.foodmanager.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class GuestImportRepository {
    private final JdbcClient jdbc;

    GuestImportRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Receipt> receipt(UUID user, UUID key) {
        return jdbc.sql("SELECT request_hash, report::text FROM user_import_requests WHERE user_id=:user AND request_key=:key")
                .param("user", user).param("key", key)
                .query((rs, row) -> new Receipt(rs.getString(1), rs.getString(2))).optional();
    }

    public List<DishKey> dishes(List<Long> keys) {
        return jdbc.sql("SELECT discovery_key,id,active FROM dishes WHERE discovery_key IN (:keys)")
                .param("keys", keys)
                .query((rs, row) -> new DishKey(rs.getLong(1), rs.getObject(2, UUID.class), rs.getBoolean(3))).list();
    }

    public void saveReceipt(UUID user, UUID key, String hash, String report) {
        jdbc.sql("""
                INSERT INTO user_import_requests(user_id,request_key,request_hash,report)
                VALUES (:user,:key,:hash,CAST(:report AS jsonb))
                """).param("user", user).param("key", key).param("hash", hash).param("report", report).update();
    }

    public record Receipt(String hash, String report) {}
    public record DishKey(long key, UUID id, boolean active) {}
}
