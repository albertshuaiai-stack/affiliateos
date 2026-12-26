package com.affiliateos.backend.identity;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
class EmailOutboxMigrationPostgresIntegrationTests {

    @Container
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:16-alpine")
                    .withDatabaseName("affiliateos_outbox_migration_test")
                    .withUsername("affiliateos_test")
                    .withPassword("affiliateos_test")
                    .withInitScript("db/init/create-affiliateos-app-role.sql");

    @Test
    void shouldBackfillClaimCountsForAllHistoricalOutboxStates()
            throws SQLException {

        migrateTo("6");

        UUID userId = UUID.randomUUID();
        UUID pendingOutboxId = UUID.randomUUID();
        UUID processingOutboxId = UUID.randomUUID();

        try (Connection connection = openConnection()) {

            insertUser(connection, userId);

            insertOutbox(
                    connection,
                    pendingOutboxId,
                    userId,
                    "PENDING",
                    4
            );

            insertOutbox(
                    connection,
                    processingOutboxId,
                    userId,
                    "PROCESSING",
                    7
            );
        }

        // V7 converts historical PROCESSING records to PENDING.
        migrateTo("7");

        try (Connection connection = openConnection()) {

            assertEquals(
                    "PENDING",
                    loadStatus(connection, processingOutboxId),
                    "V7 must recover historical PROCESSING records"
            );

            assertEquals(
                    7,
                    loadInteger(
                            connection,
                            processingOutboxId,
                            "claim_count"
                    ),
                    "V7 must preserve historical PROCESSING claim count"
            );
        }

        // V8 must backfill every historical row, including PENDING.
        migrateTo(null);

        try (Connection connection = openConnection()) {

            assertOutboxState(
                    connection,
                    pendingOutboxId,
                    4
            );

            assertOutboxState(
                    connection,
                    processingOutboxId,
                    7
            );
        }
    }

    private static void migrateTo(String target) {

        var configuration = Flyway.configure()
                .dataSource(
                        POSTGRES.getJdbcUrl(),
                        POSTGRES.getUsername(),
                        POSTGRES.getPassword()
                )
                .locations("classpath:db/migration");

        if (target != null) {
            configuration.target(target);
        }

        configuration.load().migrate();
    }

    private static Connection openConnection() throws SQLException {
        return DriverManager.getConnection(
                POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(),
                POSTGRES.getPassword()
        );
    }

    private static void insertUser(
            Connection connection,
            UUID userId
    ) throws SQLException {

        String sql = """
                INSERT INTO users (
                    id,
                    email,
                    display_name,
                    password_hash,
                    status
                )
                VALUES (?, ?, ?, ?, 'PENDING_VERIFICATION')
                """;

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setObject(1, userId);
            statement.setString(
                    2,
                    "outbox-migration-" + userId + "@example.com"
            );
            statement.setString(3, "Migration Test");
            statement.setString(4, "test-password-hash");

            assertEquals(1, statement.executeUpdate());
        }
    }

    private static void insertOutbox(
            Connection connection,
            UUID outboxId,
            UUID userId,
            String status,
            int attemptCount
    ) throws SQLException {

        String sql = """
                INSERT INTO email_outbox (
                    id,
                    event_type,
                    aggregate_id,
                    recipient_email,
                    payload_ciphertext,
                    payload_nonce,
                    encryption_key_version,
                    status,
                    attempt_count,
                    locked_at
                )
                VALUES (
                    ?, 'EMAIL_VERIFICATION_REQUESTED', ?, ?,
                    ?, ?, 'test-key-v1', ?, ?, 
                    CASE WHEN ? = 'PROCESSING'
                         THEN CURRENT_TIMESTAMP
                         ELSE NULL
                    END
                )
                """;

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setObject(1, outboxId);
            statement.setObject(2, userId);
            statement.setString(
                    3,
                    "outbox-migration-" + userId + "@example.com"
            );
            statement.setBytes(4, new byte[]{1, 2, 3});
            statement.setBytes(
                    5,
                    new byte[]{
                            1, 2, 3, 4, 5, 6,
                            7, 8, 9, 10, 11, 12
                    }
            );
            statement.setString(6, status);
            statement.setInt(7, attemptCount);
            statement.setString(8, status);

            assertEquals(1, statement.executeUpdate());
        }
    }

    private static void assertOutboxState(
            Connection connection,
            UUID outboxId,
            int expectedClaimCount
    ) throws SQLException {

        String sql = """
                SELECT
                    status,
                    attempt_count,
                    claim_count,
                    delivery_attempt_count,
                    payload_ciphertext,
                    payload_nonce,
                    locked_at,
                    lease_until,
                    claim_token
                FROM email_outbox
                WHERE id = ?
                """;

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setObject(1, outboxId);

            try (ResultSet result = statement.executeQuery()) {

                assertTrue(
                        result.next(),
                        "Expected historical outbox row to exist"
                );

                assertEquals("PENDING", result.getString("status"));
                assertEquals(
                        expectedClaimCount,
                        result.getInt("attempt_count")
                );
                assertEquals(
                        expectedClaimCount,
                        result.getInt("claim_count")
                );
                assertEquals(
                        0,
                        result.getInt("delivery_attempt_count")
                );

                assertNotNull(
                        result.getBytes("payload_ciphertext"),
                        "Migration must preserve encrypted payload"
                );

                assertEquals(
                        12,
                        result.getBytes("payload_nonce").length
                );

                assertEquals(
                        null,
                        result.getTimestamp("locked_at")
                );
                assertEquals(
                        null,
                        result.getTimestamp("lease_until")
                );
                assertEquals(
                        null,
                        result.getObject("claim_token")
                );

                assertTrue(
                        !result.next(),
                        "Outbox ID must identify exactly one row"
                );
            }
        }
    }

    private static String loadStatus(
            Connection connection,
            UUID outboxId
    ) throws SQLException {

        String sql = """
                SELECT status
                FROM email_outbox
                WHERE id = ?
                """;

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setObject(1, outboxId);

            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                return result.getString(1);
            }
        }
    }

    private static int loadInteger(
            Connection connection,
            UUID outboxId,
            String column
    ) throws SQLException {

        if (!column.equals("claim_count")) {
            throw new IllegalArgumentException("Unexpected column");
        }

        String sql = """
                SELECT claim_count
                FROM email_outbox
                WHERE id = ?
                """;

        try (PreparedStatement statement =
                     connection.prepareStatement(sql)) {

            statement.setObject(1, outboxId);

            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                return result.getInt(1);
            }
        }
    }
}
