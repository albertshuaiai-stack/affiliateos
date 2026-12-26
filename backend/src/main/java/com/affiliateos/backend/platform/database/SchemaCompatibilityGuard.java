package com.affiliateos.backend.platform.database;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigInteger;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.regex.Pattern;

public class SchemaCompatibilityGuard
        implements SmartInitializingSingleton {

    private static final Pattern VERSION_PATTERN =
            Pattern.compile("[0-9]+(?:\\.[0-9]+)*");

    private static final String FAILED_MIGRATIONS_SQL = """
            SELECT COUNT(*)
            FROM public.flyway_schema_history
            WHERE success = FALSE
            """;

    private static final String LATEST_VERSION_SQL = """
            SELECT version
            FROM public.flyway_schema_history
            WHERE success = TRUE
              AND version IS NOT NULL
            ORDER BY installed_rank DESC
            LIMIT 1
            """;

    private final JdbcTemplate jdbcTemplate;
    private final SchemaCompatibilityProperties properties;

    public SchemaCompatibilityGuard(
            JdbcTemplate jdbcTemplate,
            SchemaCompatibilityProperties properties
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.properties = properties;
    }

    @Override
    public void afterSingletonsInstantiated() {
        validateSchemaCompatibility();
    }

    void validateSchemaCompatibility() {
        String minimum = normalizeVersion(
                properties.getMinimumVersion(),
                "minimum"
        );
        String maximum = normalizeVersion(
                properties.getMaximumVersion(),
                "maximum"
        );

        if (compareVersions(minimum, maximum) > 0) {
            throw new IllegalStateException(
                    "Schema compatibility minimum version exceeds maximum version."
            );
        }

        try {
            SchemaState state = jdbcTemplate.execute(
                    (ConnectionCallback<SchemaState>) connection -> {
                        boolean originalReadOnly = connection.isReadOnly();

                        try {
                            if (!originalReadOnly) {
                                connection.setReadOnly(true);
                            }

                            int failedMigrations;

                            try (PreparedStatement statement =
                                         connection.prepareStatement(
                                                 FAILED_MIGRATIONS_SQL
                                         );
                                 ResultSet resultSet = statement.executeQuery()) {
                                if (!resultSet.next()) {
                                    throw new IllegalStateException(
                                            "Unable to read Flyway failed migration count."
                                    );
                                }

                                failedMigrations = resultSet.getInt(1);
                            }

                            String latestVersion = null;

                            try (PreparedStatement statement =
                                         connection.prepareStatement(
                                                 LATEST_VERSION_SQL
                                         );
                                 ResultSet resultSet = statement.executeQuery()) {
                                if (resultSet.next()) {
                                    latestVersion = resultSet.getString("version");
                                }
                            }

                            return new SchemaState(
                                    failedMigrations,
                                    latestVersion
                            );
                        } finally {
                            if (!originalReadOnly) {
                                connection.setReadOnly(false);
                            }
                        }
                    }
            );

            if (state == null || state.failedMigrationCount() > 0) {
                throw new IllegalStateException(
                        "Flyway schema history contains failed migrations."
                );
            }

            if (state.latestVersion() == null) {
                throw new IllegalStateException(
                        "Flyway schema history contains no successful versioned migration."
                );
            }

            String current = normalizeVersion(
                    state.latestVersion(),
                    "current schema"
            );

            if (compareVersions(current, minimum) < 0
                    || compareVersions(current, maximum) > 0) {
                throw new IllegalStateException(
                        "Database schema version " + current
                                + " is outside the supported range "
                                + minimum + "–" + maximum + "."
                );
            }
        } catch (DataAccessException exception) {
            throw new IllegalStateException(
                    "Unable to verify database schema compatibility. "
                            + "Backend startup is rejected.",
                    exception
            );
        }
    }

    private record SchemaState(
            int failedMigrationCount,
            String latestVersion
    ) {
    }

    private static String normalizeVersion(
            String version,
            String description
    ) {
        if (version == null || !VERSION_PATTERN.matcher(version).matches()) {
            throw new IllegalStateException(
                    "Invalid " + description + " schema version: " + version
            );
        }

        return version;
    }

    private static int compareVersions(String left, String right) {
        String[] leftParts = left.split("\\.");
        String[] rightParts = right.split("\\.");

        int length = Math.max(leftParts.length, rightParts.length);

        for (int i = 0; i < length; i++) {
            BigInteger leftPart = i < leftParts.length
                    ? new BigInteger(leftParts[i])
                    : BigInteger.ZERO;

            BigInteger rightPart = i < rightParts.length
                    ? new BigInteger(rightParts[i])
                    : BigInteger.ZERO;

            int comparison = leftPart.compareTo(rightPart);

            if (comparison != 0) {
                return comparison;
            }
        }

        return 0;
    }
}
