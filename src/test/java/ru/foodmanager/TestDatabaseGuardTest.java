package ru.foodmanager;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import ru.foodmanager.validation.TestDatabaseGuard;

import static org.assertj.core.api.Assertions.assertThat;

class TestDatabaseGuardTest {
    private ApplicationContextRunner context(String url) {
        return new ApplicationContextRunner().withInitializer(c -> c.getEnvironment().setActiveProfiles("test"))
                .withUserConfiguration(TestDatabaseGuard.class).withPropertyValues("spring.datasource.url=" + url);
    }

    @Test
    void rejectsPersonalDatabaseBeforeCreatingAnyDataSource() {
        context("jdbc:postgresql://localhost:5432/foodManagerDB").run(c -> {
            assertThat(c).hasFailed();
            assertThat(c.getStartupFailure()).hasMessageContaining("ending in _test");
        });
    }

    @Test
    void acceptsExplicitDedicatedDatabaseWithoutOpeningConnections() {
        context("jdbc:postgresql://localhost:5432/food_manager_test?sslmode=prefer")
                .run(c -> assertThat(c).hasNotFailed());
    }

    @Test
    void rejectsAmbiguousOrMissingDatabaseNames() {
        for (String url : new String[]{"", "jdbc:postgresql:food_manager_test", "jdbc:postgresql://localhost/food_manager_test/other", "jdbc:postgresql://localhost/food_manager_test#ignored"})
            context(url).run(c -> assertThat(c).hasFailed());
    }
}
