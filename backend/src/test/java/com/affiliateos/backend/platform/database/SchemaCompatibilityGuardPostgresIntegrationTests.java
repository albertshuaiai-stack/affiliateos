package com.affiliateos.backend.platform.database;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@Testcontainers
class SchemaCompatibilityGuardPostgresIntegrationTests {

    @Container
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:16-alpine")
                    .withDatabaseName("affiliateos_test")
                    .withUsername("affiliateos_test")
                    .withPassword("affiliateos_test")
                    .withInitScript("db/init/create-affiliateos-app-role.sql");

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SchemaCompatibilityGuard schemaCompatibilityGuard;

    @Test
    void currentSchemaWithinConfiguredRangeShouldPass() {
        assertDoesNotThrow(
                schemaCompatibilityGuard::validateSchemaCompatibility
        );
    }

    @Test
    void applicationRoleShouldReadSchemaHistoryWithoutWritePrivileges() {
        String appPassword = "guard-application-test-password";

        jdbcTemplate.execute(
                "ALTER ROLE affiliateos_app LOGIN PASSWORD '" + appPassword + "'"
        );
        jdbcTemplate.execute(
                "GRANT CONNECT ON DATABASE affiliateos_test TO affiliateos_app"
        );
        jdbcTemplate.execute(
                "GRANT USAGE ON SCHEMA public TO affiliateos_app"
        );

        DriverManagerDataSource appDataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(),
                "affiliateos_app",
                appPassword
        );

        JdbcTemplate appJdbcTemplate = new JdbcTemplate(appDataSource);

        assertTrue(Boolean.TRUE.equals(appJdbcTemplate.queryForObject(
                """
                SELECT has_table_privilege(
                    current_user,
                    'public.flyway_schema_history',
                    'SELECT'
                )
                """,
                Boolean.class
        )));

        assertFalse(Boolean.TRUE.equals(appJdbcTemplate.queryForObject(
                """
                SELECT has_table_privilege(
                    current_user,
                    'public.flyway_schema_history',
                    'INSERT'
                )
                """,
                Boolean.class
        )));

        assertFalse(Boolean.TRUE.equals(appJdbcTemplate.queryForObject(
                """
                SELECT has_table_privilege(
                    current_user,
                    'public.flyway_schema_history',
                    'UPDATE'
                )
                """,
                Boolean.class
        )));

        assertFalse(Boolean.TRUE.equals(appJdbcTemplate.queryForObject(
                """
                SELECT has_table_privilege(
                    current_user,
                    'public.flyway_schema_history',
                    'DELETE'
                )
                """,
                Boolean.class
        )));

        SchemaCompatibilityGuard appGuard = new SchemaCompatibilityGuard(
                appJdbcTemplate,
                properties("9", latestSchemaVersion())
        );

        assertDoesNotThrow(appGuard::validateSchemaCompatibility);
    }

    @Test
    void schemaBelowMinimumVersionShouldBeRejected() {
        SchemaCompatibilityProperties properties = properties(String.valueOf(Integer.parseInt(latestSchemaVersion()) + 1), String.valueOf(Integer.parseInt(latestSchemaVersion()) + 1));

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> new SchemaCompatibilityGuard(
                        jdbcTemplate,
                        properties
                ).validateSchemaCompatibility()
        );

        assertTrue(exception.getMessage().contains("outside the supported range"));
    }

    @Test
    void schemaAboveMaximumVersionShouldBeRejected() {
        SchemaCompatibilityProperties properties = properties("1", String.valueOf(Integer.parseInt(latestSchemaVersion()) - 1));

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> new SchemaCompatibilityGuard(
                        jdbcTemplate,
                        properties
                ).validateSchemaCompatibility()
        );

        assertTrue(exception.getMessage().contains("outside the supported range"));
    }

    @Test
    void failedMigrationShouldRejectSchema() {
        int updated = jdbcTemplate.update("""
                UPDATE public.flyway_schema_history
                SET success = FALSE
                WHERE version = '9'
                """);

        assertTrue(updated > 0);

        try {
            IllegalStateException exception = assertThrows(
                    IllegalStateException.class,
                    schemaCompatibilityGuard::validateSchemaCompatibility
            );

            assertTrue(exception.getMessage().contains("failed migrations"));
        } finally {
            jdbcTemplate.update("""
                    UPDATE public.flyway_schema_history
                    SET success = TRUE
                    WHERE version = '9'
                    """);
        }
    }

    @Test
    void missingSchemaHistoryTableShouldRejectSchema() {
        jdbcTemplate.execute("""
                ALTER TABLE public.flyway_schema_history
                RENAME TO flyway_schema_history_guard_test
                """);

        try {
            IllegalStateException exception = assertThrows(
                    IllegalStateException.class,
                    schemaCompatibilityGuard::validateSchemaCompatibility
            );

            assertTrue(exception.getMessage().contains(
                    "Unable to verify database schema compatibility"
            ));
        } finally {
            jdbcTemplate.execute("""
                    ALTER TABLE public.flyway_schema_history_guard_test
                    RENAME TO flyway_schema_history
                    """);
        }
    }

    @Test
    void minimumVersionGreaterThanMaximumVersionShouldBeRejected() {
        SchemaCompatibilityProperties properties = properties("10", "9");

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> new SchemaCompatibilityGuard(
                        jdbcTemplate,
                        properties
                ).validateSchemaCompatibility()
        );

        assertTrue(exception.getMessage().contains(
                "minimum version exceeds maximum version"
        ));
    }

    @Test
    void databaseConnectionFailureShouldRejectSchemaValidation() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:postgresql://127.0.0.1:1/affiliateos_test?connectTimeout=1",
                "affiliateos_test",
                "affiliateos_test"
        );

        SchemaCompatibilityGuard guard = new SchemaCompatibilityGuard(
                new JdbcTemplate(dataSource),
                properties("9", "9")
        );

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                guard::validateSchemaCompatibility
        );

        assertTrue(exception.getMessage().contains(
                "Unable to verify database schema compatibility"
        ));
        assertTrue(exception.getCause() != null);
    }

    private String latestSchemaVersion() {
        String version = jdbcTemplate.queryForObject(
                """
                SELECT version
                FROM public.flyway_schema_history
                WHERE success = TRUE
                  AND version IS NOT NULL
                ORDER BY installed_rank DESC
                LIMIT 1
                """,
                String.class
        );
        if (version == null) {
            throw new IllegalStateException("No successful migration version found");
        }
        return version;
    }

    private static SchemaCompatibilityProperties properties(
            String minimum,
            String maximum
    ) {
        SchemaCompatibilityProperties properties =
                new SchemaCompatibilityProperties();

        properties.setMinimumVersion(minimum);
        properties.setMaximumVersion(maximum);

        return properties;
    }
}
