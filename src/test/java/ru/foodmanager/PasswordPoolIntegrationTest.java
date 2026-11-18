package ru.foodmanager;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import ru.foodmanager.identity.AccountService;

import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "spring.datasource.hikari.maximum-pool-size=2")
@ActiveProfiles("test")
@Import(PasswordPoolIntegrationTest.EncoderConfiguration.class)
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = ".+")
class PasswordPoolIntegrationTest {
    @Autowired
    AccountService accounts;
    @Autowired
    PausingEncoder encoder;
    @Autowired
    JdbcTemplate jdbc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("TEST_DB_USER", "food_test"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("TEST_DB_PASSWORD", ""));
    }

    @Test
    void twentyPasswordChecksCanRunWithoutOccupyingTwoDatabaseConnections() throws Exception {
        String login = "pool_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        UUID user = accounts.register(login, "pool test password 123");
        var executor = Executors.newFixedThreadPool(20);
        var futures = new ArrayList<Future<UUID>>();
        try {
            for (int i = 0; i < 20; i++)
                futures.add(executor.submit(() -> accounts.authenticate(login, "pool test password 123").id()));
            boolean allEntered;
            try {
                allEntered = encoder.entered.await(5, TimeUnit.SECONDS);
            } finally {
                encoder.release.countDown();
            }
            assertThat(allEntered).as("All 20 password checks must reach the CPU phase with only two database connections").isTrue();
            for (var future : futures) assertThat(future.get(10, TimeUnit.SECONDS)).isEqualTo(user);
        } finally {
            encoder.release.countDown();
            executor.shutdownNow();
            executor.awaitTermination(10, TimeUnit.SECONDS);
            jdbc.update("DELETE FROM users WHERE id=?", user);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class EncoderConfiguration {
        @Bean
        @Primary
        PausingEncoder pausingEncoder() {
            return new PausingEncoder();
        }
    }

    static class PausingEncoder implements PasswordEncoder {
        final CountDownLatch entered = new CountDownLatch(20), release = new CountDownLatch(1);

        @Override
        public String encode(CharSequence value) {
            return "fixture-only-password-hash";
        }

        @Override
        public boolean matches(CharSequence raw, String encoded) {
            entered.countDown();
            try {
                if (!release.await(10, TimeUnit.SECONDS))
                    throw new IllegalStateException("Test password barrier timed out");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
            return true;
        }
    }
}
