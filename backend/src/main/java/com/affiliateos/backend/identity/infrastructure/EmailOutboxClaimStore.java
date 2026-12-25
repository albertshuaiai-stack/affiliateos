package com.affiliateos.backend.identity.infrastructure;

import com.affiliateos.backend.identity.application.ClaimedEmailOutboxMessage;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * PostgreSQL-specific atomic claim operations for the email outbox.
 *
 * This store must be invoked inside the claim service transaction.
 * It does not perform network operations.
 */
@Repository
public class EmailOutboxClaimStore {

    private static final String CLAIM_SQL = """
            WITH candidates AS (
                SELECT id
                FROM email_outbox
                WHERE
                    (
                        status = 'PENDING'
                        AND available_at <= :now
                    )
                    OR
                    (
                        status = 'PROCESSING'
                        AND lease_until <= :now
                    )
                ORDER BY
                    CASE
                        WHEN status = 'PROCESSING' THEN lease_until
                        ELSE available_at
                    END,
                    created_at,
                    id
                LIMIT :batchSize
                FOR UPDATE SKIP LOCKED
            )
            UPDATE email_outbox AS message
            SET
                status = 'PROCESSING',
                locked_at = :now,
                lease_until = :leaseUntil,
                claim_token = gen_random_uuid(),
                claim_count = message.claim_count + 1,
                sent_at = NULL,
                last_error = NULL
            FROM candidates
            WHERE message.id = candidates.id
            RETURNING
                message.id,
                message.aggregate_id,
                message.event_type,
                message.recipient_email,
                message.payload_ciphertext,
                message.payload_nonce,
                message.encryption_key_version,
                message.claim_token,
                message.lease_until
            """;

    private static final RowMapper<ClaimedEmailOutboxMessage> CLAIMED_MESSAGE_ROW_MAPPER =
            EmailOutboxClaimStore::mapClaimedMessage;

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public EmailOutboxClaimStore(
            NamedParameterJdbcTemplate jdbcTemplate
    ) {
        this.jdbcTemplate = Objects.requireNonNull(
                jdbcTemplate,
                "JDBC template cannot be null"
        );
    }

    public List<ClaimedEmailOutboxMessage> claimAvailable(
            int batchSize,
            Instant now,
            Instant leaseUntil
    ) {

        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("batchSize", batchSize)
                .addValue("now", Timestamp.from(now))
                .addValue("leaseUntil", Timestamp.from(leaseUntil));

        return jdbcTemplate.query(
                CLAIM_SQL,
                parameters,
                CLAIMED_MESSAGE_ROW_MAPPER
        );
    }

    private static ClaimedEmailOutboxMessage mapClaimedMessage(
            ResultSet resultSet,
            int rowNumber
    ) throws SQLException {

        Timestamp leaseUntilTimestamp =
                resultSet.getTimestamp("lease_until");

        return new ClaimedEmailOutboxMessage(
                resultSet.getObject("id", java.util.UUID.class),
                resultSet.getObject("aggregate_id", java.util.UUID.class),
                resultSet.getString("event_type"),
                resultSet.getString("recipient_email"),
                resultSet.getBytes("payload_ciphertext"),
                resultSet.getBytes("payload_nonce"),
                resultSet.getString("encryption_key_version"),
                resultSet.getObject("claim_token", java.util.UUID.class),
                leaseUntilTimestamp.toInstant()
        );
    }
}
