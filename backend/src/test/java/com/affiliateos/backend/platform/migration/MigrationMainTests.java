package com.affiliateos.backend.platform.migration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MigrationMainTests {

    private static final String JDBC_URL =
            "AFFILIATEOS_MIGRATION_DB_URL";

    private static final String JDBC_USERNAME =
            "AFFILIATEOS_MIGRATION_DB_USERNAME";

    private static final String PASSWORD_FILE =
            "AFFILIATEOS_MIGRATION_DB_PASSWORD_FILE";

    @TempDir
    Path tempDir;

    @Test
    void shouldRejectMissingJdbcUrl() {
        Map<String, String> environment = new HashMap<>();
        environment.put(JDBC_USERNAME, "affiliateos_migrator");
        environment.put(PASSWORD_FILE, tempDir.resolve("password").toString());

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> MigrationMain.run(environment)
        );

        assertTrue(exception.getMessage().contains(JDBC_URL));
    }

    @Test
    void shouldRejectMissingJdbcUsername() {
        Map<String, String> environment = new HashMap<>();
        environment.put(JDBC_URL, "jdbc:postgresql://localhost/test");
        environment.put(PASSWORD_FILE, tempDir.resolve("password").toString());

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> MigrationMain.run(environment)
        );

        assertTrue(exception.getMessage().contains(JDBC_USERNAME));
    }

    @Test
    void shouldRejectMissingPasswordFileConfiguration() {
        Map<String, String> environment = new HashMap<>();
        environment.put(JDBC_URL, "jdbc:postgresql://localhost/test");
        environment.put(JDBC_USERNAME, "affiliateos_migrator");

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> MigrationMain.run(environment)
        );

        assertTrue(exception.getMessage().contains(PASSWORD_FILE));
    }

    @Test
    void shouldRejectMissingPasswordFile() {
        Path passwordFile = tempDir.resolve("missing-password");

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> MigrationMain.run(environment(passwordFile))
        );

        assertEquals(
                "Migration password file is missing or unreadable.",
                exception.getMessage()
        );
    }

    @Test
    void shouldRejectEmptyPasswordFile() throws IOException {
        Path passwordFile = tempDir.resolve("empty-password");
        Files.writeString(passwordFile, "\n");

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> MigrationMain.run(environment(passwordFile))
        );

        assertEquals(
                "Migration password file is empty.",
                exception.getMessage()
        );
    }

    private Map<String, String> environment(Path passwordFile) {
        Map<String, String> environment = new HashMap<>();
        environment.put(JDBC_URL, "jdbc:postgresql://localhost/test");
        environment.put(JDBC_USERNAME, "affiliateos_migrator");
        environment.put(PASSWORD_FILE, passwordFile.toString());
        return environment;
    }
}
