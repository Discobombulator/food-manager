package ru.foodmanager.validation;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * JDBC equivalent of entity schema validation; runs after Liquibase, before accepting traffic.
 */
@Component
@DependsOnDatabaseInitialization
public class SchemaContractValidator implements InitializingBean {
    private final JdbcTemplate jdbc;
    private final Map<String, Map<String, Column>> expected;
    public SchemaContractValidator(JdbcTemplate jdbc, ObjectMapper mapper) throws Exception {
        this.jdbc = jdbc;
        try (var stream = new ClassPathResource("db/schema-contract.json").getInputStream()) {
            expected = mapper.readValue(stream, new TypeReference<>() {
            });
        }
    }

    @Override
    public void afterPropertiesSet() {
        validate();
    }

    public void validate() {
        Map<String, Map<String, Column>> actual = new TreeMap<>();
        jdbc.query("""
                SELECT c.relname,a.attname,format_type(a.atttypid,a.atttypmod) AS type,
                       a.attnotnull,a.attgenerated::text AS generated
                FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
                JOIN pg_attribute a ON a.attrelid=c.oid
                WHERE n.nspname=current_schema() AND c.relkind='r' AND a.attnum>0 AND NOT a.attisdropped
                """, (org.springframework.jdbc.core.RowCallbackHandler) rs -> actual.computeIfAbsent(rs.getString("relname"), key -> new TreeMap<>())
                .put(rs.getString("attname"), new Column(rs.getString("type"), rs.getBoolean("attnotnull"), rs.getString("generated"))));
        List<String> errors = new ArrayList<>();
        expected.forEach((table, columns) -> {
            var found = actual.get(table);
            if (found == null) {
                errors.add("missing table " + table);
                return;
            }
            columns.forEach((name, column) -> {
                var value = found.get(name);
                if (!column.equals(value)) errors.add(table + "." + name + ": expected " + column + ", found " + value);
            });
            found.keySet().stream().filter(name -> !columns.containsKey(name)).forEach(name -> errors.add("unexpected column " + table + "." + name));
        });
        if (!errors.isEmpty())
            throw new IllegalStateException("Database schema does not match the application contract: " + String.join("; ", errors) + ". Apply the matching migrations; do not edit applied migrations.");
    }

    public record Column(String type, boolean required, String generated) {
    }
}
