package com.affiliateos.backend.platform.migration;

import org.flywaydb.core.Flyway;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

public final class MigrationMain {

    private static final String JDBC_URL =
            "AFFILIATEOS_MIGRATION_DB_URL";

    private static final String JDBC_USERNAME =
            "AFFILIATEOS_MIGRATION_DB_USERNAME";

    private static final String PASSWORD_FILE =
            "AFFILIATEOS_MIGRATION_DB_PASSWORD_FILE";

    private MigrationMain() {
    }

    public static void main(String[] args) {
        int exitCode;

        try {
            exitCode = run(System.getenv());
        } catch (Exception exception) {
            System.err.println(
                    "AffiliateOS database migration failed. Cause type: "
                            + exception.getClass().getSimpleName()
            );
            exitCode = 1;
        }

        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    static int run(Map<String, String> environment) throws IOException {
        String jdbcUrl = requireEnvironmentValue(environment, JDBC_URL);
        String username = requireEnvironmentValue(environment, JDBC_USERNAME);
        Path passwordPath = Path.of(
                requireEnvironmentValue(environment, PASSWORD_FILE)
        );

        String password = readPassword(passwordPath);

        Flyway flyway = Flyway.configure()
                .dataSource(jdbcUrl, username, password)
                .locations("classpath:db/migration")
                .validateOnMigrate(true)
                .initSql("SET ROLE affiliateos_owner")
                .load();

        flyway.migrate();

        System.out.println(
                "AffiliateOS database migration completed successfully."
        );

        return 0;
    }

    private static String requireEnvironmentValue(
            Map<String, String> environment,
            String name
    ) {
        String value = environment.get(name);

        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(
                    "Required migration configuration is missing: " + name
            );
        }

        return value;
    }

    private static String readPassword(Path passwordPath)
            throws IOException {
        if (!Files.isRegularFile(passwordPath)
                || !Files.isReadable(passwordPath)) {
            throw new IllegalArgumentException(
                    "Migration password file is missing or unreadable."
            );
        }

        String password = Files.readString(
                passwordPath,
                StandardCharsets.UTF_8
        );

        if (password.endsWith("\n")) {
            password = password.substring(0, password.length() - 1);

            if (password.endsWith("\r")) {
                password = password.substring(0, password.length() - 1);
            }
        }

        if (password.isEmpty()) {
            throw new IllegalArgumentException(
                    "Migration password file is empty."
            );
        }

        return password;
    }
}
