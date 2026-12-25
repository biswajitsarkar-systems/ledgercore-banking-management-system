package io.github.biswajitsarkarsystems.ledgercore.integration;

import org.junit.jupiter.api.Tag;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.mysql.MySQLContainer;

@Tag("integration")
@SpringBootTest
public abstract class AbstractMySqlIntegrationTest {

    private static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4")
            .withDatabaseName("ledgercore_test")
            .withUsername("ledgercore_test")
            .withPassword("ledgercore_test_pass")
            .withCommand("--default-time-zone=+00:00", "--log-bin-trust-function-creators=1");

    static {
        MYSQL.start();
    }

    @DynamicPropertySource
    static void registerMySqlProperties(DynamicPropertyRegistry registry) {
        registry.add(
                "spring.datasource.url",
                () -> String.format(
                        "jdbc:mysql://%s:%d/%s?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true",
                        MYSQL.getHost(),
                        MYSQL.getFirstMappedPort(),
                        MYSQL.getDatabaseName()));
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "20");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("app.bootstrap-admin.enabled", () -> "false");
        registry.add(
                "app.jwt.secret",
                () -> "ledgercore-integration-test-jwt-secret-key-256-bit-minimum-length!");
        registry.add("app.jwt.cookie-secure", () -> "false");
    }
}