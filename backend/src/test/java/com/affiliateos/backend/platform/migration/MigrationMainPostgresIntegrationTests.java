package com.affiliateos.backend.platform.migration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
class MigrationMainPostgresIntegrationTests {

    private static final String OWNER_ROLE = "affiliateos_owner";
    private static final String MIGRATOR_ROLE = "affiliateos_migrator";
    private static final String MIGRATOR_PASSWORD =
            "migration-test-password";

    @Container
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:16-alpine")
                    .withDatabaseName("affiliateos_migration_runner_test")
                    .withUsername("affiliateos_test")
                    .withPassword("affiliateos_test");

    @TempDir
    Path tempDir;

    @Test
    void shouldRunAllMigrationsAsOwnerUsingMigratorLogin() throws Exception {
        createMigrationRoles();

        Path passwordFile = tempDir.resolve("migration-password");
        Files.writeString(passwordFile, MIGRATOR_PASSWORD);

        Map<String, String> environment = new HashMap<>();
        environment.put(
                "AFFILIATEOS_MIGRATION_DB_URL",
                POSTGRES.getJdbcUrl()
        );
        environment.put(
                "AFFILIATEOS_MIGRATION_DB_USERNAME",
                MIGRATOR_ROLE
        );
        environment.put(
                "AFFILIATEOS_MIGRATION_DB_PASSWORD_FILE",
                passwordFile.toString()
        );

        assertMigratorCannotCreateObjectsWithoutRoleSwitch();

        assertEquals(0, MigrationMain.run(environment));

        assertMigrationVersions();
        assertObjectOwner("users");
        assertObjectOwner("email_outbox");
        assertObjectOwner("flyway_schema_history");
    }

    private void createMigrationRoles() throws SQLException {
        try (Connection connection = openAdminConnection();
             Statement statement = connection.createStatement()) {

            statement.execute(
                    "CREATE ROLE " + OWNER_ROLE + " NOLOGIN"
            );

            statement.execute(
                    "CREATE ROLE " + MIGRATOR_ROLE
                            + " LOGIN PASSWORD '" + MIGRATOR_PASSWORD + "'"
            );

            statement.execute(
                    "CREATE ROLE affiliateos_app NOLOGIN"
            );

            statement.execute(
                    "GRANT " + OWNER_ROLE + " TO " + MIGRATOR_ROLE
                            + " WITH SET TRUE, INHERIT FALSE"
            );

            statement.execute(
                    "GRANT USAGE, CREATE ON SCHEMA public TO " + OWNER_ROLE
            );
        }
    }

    private void assertMigratorCannotCreateObjectsWithoutRoleSwitch()
            throws SQLException {

        try (Connection connection = openMigratorConnection();
             Statement statement = connection.createStatement()) {

            assertThrows(
                    SQLException.class,
                    () -> statement.execute(
                            "CREATE TABLE public.migration_permission_probe "
                                    + "(id INTEGER)"
                    )
            );
        }
    }

    private void assertMigrationVersions() throws Exception {
        List<String> versions = expectedMigrationVersions();

        try (Connection connection = openAdminConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT version
                     FROM flyway_schema_history
                     WHERE success = TRUE
                     ORDER BY installed_rank
                     """);
             ResultSet result = statement.executeQuery()) {

            int index = 0;

            while (result.next()) {
                assertTrue(
                        index < versions.size(),
                        "Unexpected additional successful migration"
                );

                assertEquals(
                        versions.get(index),
                        result.getString("version")
                );

                index++;
            }

            assertEquals(
                    versions.size(),
                    index,
                    "All migrations V1 through V"
                            + versions.getLast()
                            + " must succeed"
            );
        }
    }

    /*
     * Derive the expected migration versions from the same classpath
     * migration directory that Flyway applies, so the assertion does not
     * have to be edited every time a new migration is added.
     */
    private List<String> expectedMigrationVersions() throws Exception {
        URL migrationDirectory = MigrationMainPostgresIntegrationTests.class
                .getClassLoader()
                .getResource("db/migration");

        if (migrationDirectory == null) {
            throw new IllegalStateException(
                    "Migration directory is missing from the classpath."
            );
        }

        try (Stream<Path> files = Files.list(Path.of(migrationDirectory.toURI()))) {
            return files
                    .map(path -> path.getFileName().toString())
                    .filter(name -> name.matches("V\\d+__.*\\.sql"))
                    .map(name -> name.substring(1, name.indexOf("__")))
                    .sorted(Comparator.comparingInt(Integer::parseInt))
                    .toList();
        }
    }

    private void assertObjectOwner(String tableName) throws SQLException {
        String sql = """
                SELECT pg_get_userbyid(c.relowner)
                FROM pg_class c
                JOIN pg_namespace n ON n.oid = c.relnamespace
                WHERE n.nspname = 'public'
                  AND c.relname = ?
                  AND c.relkind IN ('r', 'p')
                """;

        try (Connection connection = openAdminConnection();
             PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setString(1, tableName);

            try (ResultSet result = statement.executeQuery()) {
                assertTrue(
                        result.next(),
                        "Expected table to exist: " + tableName
                );

                assertEquals(
                        OWNER_ROLE,
                        result.getString(1),
                        "Table must be owned by " + OWNER_ROLE
                                + ": " + tableName
                );

                assertTrue(
                        !result.next(),
                        "Expected exactly one matching table"
                );
            }
        }
    }

    private Connection openAdminConnection() throws SQLException {
        return DriverManager.getConnection(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
        );
    }

    private Connection openMigratorConnection() throws SQLException {
        return DriverManager.getConnection(
                POSTGRES.getJdbcUrl(),
                MIGRATOR_ROLE,
                MIGRATOR_PASSWORD
        );
    }
}
