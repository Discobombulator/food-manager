package ru.foodmanager;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ru.foodmanager.service.AccountService;
import ru.foodmanager.service.AutentigoClient;
import java.time.Instant;

import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "spring.datasource.hikari.maximum-pool-size=2")
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = ".+")
class PasswordPoolIntegrationTest {
    @Autowired
    AccountService accounts;
    @MockitoBean
    AutentigoClient autentigo;
    @Autowired
    JdbcTemplate jdbc;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("TEST_DB_USER", "food_test"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("TEST_DB_PASSWORD", ""));
    }

    @Test
    void twentyDelegatedLoginsCanWaitWithoutOccupyingDatabaseConnections() throws Exception {
        String email = UUID.randomUUID() + "@example.test";
        UUID user = UUID.randomUUID();
        var entered = new CountDownLatch(20);
        var release = new CountDownLatch(1);
        doAnswer(call -> {
            entered.countDown();
            if (!release.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Autentigo test barrier timed out");
            }
            return new AutentigoClient.VerifiedCredentials(user, user.toString(), Instant.now().plusSeconds(3600));
        }).when(autentigo).verify(email, "pool test password 123");
        var executor = Executors.newFixedThreadPool(20);
        var futures = new ArrayList<Future<UUID>>();
        try {
            for (int i = 0; i < 20; i++)
                futures.add(executor.submit(() -> accounts.authenticate(email, "pool test password 123").account().id()));
            boolean allEntered;
            try {
                allEntered = entered.await(5, TimeUnit.SECONDS);
            } finally {
                release.countDown();
            }
            assertThat(allEntered).as("All 20 login requests must reach Autentigo with only two database connections").isTrue();
            for (var future : futures) assertThat(future.get(10, TimeUnit.SECONDS)).isEqualTo(user);
        } finally {
            release.countDown();
            executor.shutdownNow();
            executor.awaitTermination(10, TimeUnit.SECONDS);
            jdbc.update("DELETE FROM user_profiles WHERE user_id=?", user);
        }
    }
}
