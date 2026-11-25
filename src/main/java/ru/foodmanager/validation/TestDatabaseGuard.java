package ru.foodmanager.validation;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

import java.net.URI;

/**
 * Reject unsafe test URLs before a connection pool or Liquibase can mutate the database.
 */
@Configuration(proxyBeanMethods = false)
@Profile("test")
public class TestDatabaseGuard {
    @Bean
    static BeanFactoryPostProcessor requireDedicatedTestDatabase(Environment environment) {
        return factory -> {
            String url = environment.getProperty("spring.datasource.url", "");
            boolean safe = false;
            try {
                if (url.startsWith("jdbc:postgresql://")) {
                    var uri = URI.create(url.substring(5));
                    String path = uri.getPath();
                    safe = uri.getHost() != null && path != null && path.matches("/[a-zA-Z0-9_]+_test") && uri.getFragment() == null;
                }
            } catch (IllegalArgumentException ignored) { /* Do not include credentials or URL in diagnostics. */ }
            if (!safe)
                throw new IllegalStateException("Test profile requires an explicit PostgreSQL database name ending in _test. No connection was opened. Set TEST_DB_URL to a dedicated test database; personal databases are forbidden.");
        };
    }
}
