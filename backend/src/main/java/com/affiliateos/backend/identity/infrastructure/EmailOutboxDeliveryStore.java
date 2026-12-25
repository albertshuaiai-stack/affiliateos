package com.affiliateos.backend.identity.infrastructure;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * PostgreSQL conditional updates for email outbox delivery ownership.
 *
 * Every update verifies the current claim token and unexpired lease.
 * This store does not load or modify JPA entities.
 */
@Repository
public class EmailOutboxDeliveryStore {

    private static final String BEGIN_DELIVERY_ATTEMPT_SQL = """
            UPDATE email_outbox
            SET
                delivery_attempt_count = delivery_attempt_count + 1,
                updated_at = :now
            WHERE id = :id
              AND status = 'PROCESSING'
              AND claim_token = :claimToken
              AND lease_until > :now
            RETURNING delivery_attempt_count
            """;

    private static final String MARK_SENT_SQL = """
            UPDATE email_outbox
            SET
                status = 'SENT',
                sent_at = :now,
                last_error = NULL,
                payload_ciphertext = NULL,
                payload_nonce = NULL,
                locked_at = NULL,
                lease_until = NULL,
                claim_token = NULL,
                updated_at = :now
            WHERE id = :id
              AND status = 'PROCESSING'
              AND claim_token = :claimToken
              AND lease_until > :now
              AND delivery_attempt_count > 0
            """;

    private static final String SCHEDULE_RETRY_SQL = """
            UPDATE email_outbox
            SET
                status = 'PENDING',
                available_at = :nextAvailableAt,
                sent_at = NULL,
                last_error = :failureCode,
                locked_at = NULL,
                lease_until = NULL,
                claim_token = NULL,
                updated_at = :now
            WHERE id = :id
              AND status = 'PROCESSING'
              AND claim_token = :claimToken
              AND lease_until > :now
            """;

    private static final String MARK_FAILED_SQL = """
            UPDATE email_outbox
            SET
                status = 'FAILED',
                sent_at = NULL,
                last_error = :failureCode,
                payload_ciphertext = NULL,
                payload_nonce = NULL,
                locked_at = NULL,
                lease_until = NULL,
                claim_token = NULL,
                updated_at = :now
            WHERE id = :id
              AND status = 'PROCESSING'
              AND claim_token = :claimToken
              AND lease_until > :now
            """;

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public EmailOutboxDeliveryStore(
            NamedParameterJdbcTemplate jdbcTemplate
    ) {
        this.jdbcTemplate = Objects.requireNonNull(
                jdbcTemplate,
                "JDBC template cannot be null"
        );
    }

    public OptionalInt beginDeliveryAttempt(
            UUID id,
            UUID claimToken,
            Instant now
    ) {
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("claimToken", claimToken)
                .addValue("now", Timestamp.from(now));

        List<Integer> results = jdbcTemplate.query(
                BEGIN_DELIVERY_ATTEMPT_SQL,
                parameters,
                (resultSet, rowNumber) ->
                        resultSet.getInt("delivery_attempt_count")
        );

        if (results.isEmpty()) {
            return OptionalInt.empty();
        }

        return OptionalInt.of(results.get(0));
    }

    public boolean markSent(
            UUID id,
            UUID claimToken,
            Instant now
    ) {
        MapSqlParameterSource parameters = ownershipParameters(
                id,
                claimToken,
                now
        );

        return jdbcTemplate.update(MARK_SENT_SQL, parameters) == 1;
    }

    public boolean scheduleRetry(
            UUID id,
            UUID claimToken,
            Instant now,
            Instant nextAvailableAt,
            String failureCode
    ) {
        MapSqlParameterSource parameters = ownershipParameters(
                id,
                claimToken,
                now
        ).addValue(
                "nextAvailableAt",
                Timestamp.from(nextAvailableAt)
        ).addValue("failureCode", failureCode);

        return jdbcTemplate.update(SCHEDULE_RETRY_SQL, parameters) == 1;
    }

    public boolean markFailed(
            UUID id,
            UUID claimToken,
            Instant now,
            String failureCode
    ) {
        MapSqlParameterSource parameters = ownershipParameters(
                id,
                claimToken,
                now
        ).addValue("failureCode", failureCode);

        return jdbcTemplate.update(MARK_FAILED_SQL, parameters) == 1;
    }

    private MapSqlParameterSource ownershipParameters(
            UUID id,
            UUID claimToken,
            Instant now
    ) {
        return new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("claimToken", claimToken)
                .addValue("now", Timestamp.from(now));
    }
}
