package com.affiliateos.backend.identity;

import com.affiliateos.backend.identity.application.ClaimedEmailOutboxMessage;
import com.affiliateos.backend.identity.application.EmailOutboxClaimService;
import com.affiliateos.backend.identity.application.EmailOutboxDeliveryAttemptService;
import com.affiliateos.backend.identity.application.EmailOutboxDeliveryTransitionService;
import com.affiliateos.backend.identity.domain.EmailOutboxMessage;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.EmailOutboxRepository;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Testcontainers
class EmailOutboxDeliveryTransitionPostgresIntegrationTests {

    private static final String TEST_EVENT_TYPE =
            "TEST_EMAIL_OUTBOX_DELIVERY_TRANSITION";

    @Container
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:16-alpine")
                    .withDatabaseName("affiliateos_outbox_transition_test")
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
    private UserAccountRepository userRepository;

    @Autowired
    private EmailOutboxRepository outboxRepository;

    @Autowired
    private EmailOutboxClaimService claimService;

    @Autowired
    private EmailOutboxDeliveryAttemptService attemptService;

    @Autowired
    private EmailOutboxDeliveryTransitionService transitionService;

    @BeforeEach
    void cleanUpOwnTestMessages() {
        jdbcTemplate.update(
                "DELETE FROM email_outbox WHERE event_type = ?",
                TEST_EVENT_TYPE
        );
    }

    @Test
    void shouldMarkSentAndClearPayloadAndLease() {
        EmailOutboxMessage message = createPendingMessage();

        Instant claimTime = Instant.now();
        UUID claimToken = claimMessage(message, claimTime);

        beginAttempt(message.getId(), claimToken, claimTime.plusSeconds(1));

        Instant sentTime = claimTime.plusSeconds(2);

        assertTrue(
                transitionService.markSent(
                        message.getId(),
                        claimToken,
                        sentTime
                )
        );

        assertEquals("SENT", statusOf(message.getId()));
        assertNotNull(sentAtOf(message.getId()));
        assertNull(payloadCiphertextOf(message.getId()));
        assertNull(payloadNonceOf(message.getId()));
        assertNull(lockedAtOf(message.getId()));
        assertNull(leaseUntilOf(message.getId()));
        assertNull(claimTokenOf(message.getId()));
    }

    @Test
    void shouldScheduleRetryAndPreservePayload() {
        EmailOutboxMessage message = createPendingMessage();

        byte[] originalCiphertext = payloadCiphertextOf(message.getId());
        byte[] originalNonce = payloadNonceOf(message.getId());

        Instant claimTime = Instant.now();
        UUID claimToken = claimMessage(message, claimTime);

        Instant retryTime = claimTime.plusSeconds(30).truncatedTo(ChronoUnit.MICROS);
        Instant transitionTime = claimTime.plusSeconds(2);

        assertTrue(
                transitionService.scheduleRetry(
                        message.getId(),
                        claimToken,
                        transitionTime,
                        retryTime,
                        "PROVIDER_TEMPORARY_FAILURE"
                )
        );

        assertEquals("PENDING", statusOf(message.getId()));
        assertEquals(retryTime, availableAtOf(message.getId()));
        assertArrayEquals(originalCiphertext, payloadCiphertextOf(message.getId()));
        assertArrayEquals(originalNonce, payloadNonceOf(message.getId()));
        assertEquals(
                "PROVIDER_TEMPORARY_FAILURE",
                lastErrorOf(message.getId())
        );
        assertNull(sentAtOf(message.getId()));
        assertNull(lockedAtOf(message.getId()));
        assertNull(leaseUntilOf(message.getId()));
        assertNull(claimTokenOf(message.getId()));
    }

    @Test
    void shouldMarkFailedAndClearPayloadAndLease() {
        EmailOutboxMessage message = createPendingMessage();

        Instant claimTime = Instant.now();
        UUID claimToken = claimMessage(message, claimTime);

        Instant failedTime = claimTime.plusSeconds(2);

        assertTrue(
                transitionService.markFailed(
                        message.getId(),
                        claimToken,
                        failedTime,
                        "PROVIDER_PERMANENT_FAILURE"
                )
        );

        assertEquals("FAILED", statusOf(message.getId()));
        assertEquals(
                "PROVIDER_PERMANENT_FAILURE",
                lastErrorOf(message.getId())
        );
        assertNull(payloadCiphertextOf(message.getId()));
        assertNull(payloadNonceOf(message.getId()));
        assertNull(sentAtOf(message.getId()));
        assertNull(lockedAtOf(message.getId()));
        assertNull(leaseUntilOf(message.getId()));
        assertNull(claimTokenOf(message.getId()));
    }

    @Test
    void shouldRejectTransitionWithWrongClaimToken() {
        EmailOutboxMessage message = createPendingMessage();

        Instant claimTime = Instant.now();
        claimMessage(message, claimTime);

        assertFalse(
                transitionService.markSent(
                        message.getId(),
                        UUID.randomUUID(),
                        claimTime.plusSeconds(1)
                )
        );

        assertEquals("PROCESSING", statusOf(message.getId()));
        assertNotNull(payloadCiphertextOf(message.getId()));
        assertNotNull(claimTokenOf(message.getId()));
    }

    @Test
    void shouldRejectTransitionAfterLeaseExpires() {
        EmailOutboxMessage message = createPendingMessage();

        Instant claimTime = Instant.now();
        Instant leaseUntil = claimTime.plusSeconds(10);

        UUID claimToken = claimMessage(
                message,
                claimTime,
                leaseUntil
        );

        assertFalse(
                transitionService.markFailed(
                        message.getId(),
                        claimToken,
                        leaseUntil,
                        "PROVIDER_PERMANENT_FAILURE"
                )
        );

        assertEquals("PROCESSING", statusOf(message.getId()));
        assertEquals(claimToken, claimTokenOf(message.getId()));
        assertNotNull(payloadCiphertextOf(message.getId()));
    }

    @Test
    void oldWorkerMustNotMarkMessageSentAfterReclaim() {
        EmailOutboxMessage message = createPendingMessage();

        Instant firstClaimTime = Instant.now();
        Instant firstLeaseUntil = firstClaimTime.plusSeconds(10);

        UUID oldClaimToken = claimMessage(
                message,
                firstClaimTime,
                firstLeaseUntil
        );

        beginAttempt(
                message.getId(),
                oldClaimToken,
                firstClaimTime.plusSeconds(1)
        );

        Instant reclaimTime = firstLeaseUntil.plusSeconds(1);

        List<ClaimedEmailOutboxMessage> reclaimed =
                claimService.claimAvailable(
                        1,
                        reclaimTime,
                        reclaimTime.plusSeconds(60)
                );

        assertEquals(1, reclaimed.size());

        UUID newClaimToken = reclaimed.get(0).claimToken();

        assertNotEquals(oldClaimToken, newClaimToken);

        assertFalse(
                transitionService.markSent(
                        message.getId(),
                        oldClaimToken,
                        reclaimTime.plusSeconds(1)
                )
        );

        assertEquals("PROCESSING", statusOf(message.getId()));
        assertEquals(newClaimToken, claimTokenOf(message.getId()));
        assertNotNull(payloadCiphertextOf(message.getId()));
    }

    private EmailOutboxMessage createPendingMessage() {
        UserAccount user = userRepository.saveAndFlush(
                new UserAccount(
                        "outbox-transition-" + UUID.randomUUID()
                                + "@example.com",
                        "Outbox Transition Integration Test",
                        "integration-test-password-hash"
                )
        );

        EmailOutboxMessage message = new EmailOutboxMessage(
                UUID.randomUUID(),
                TEST_EVENT_TYPE,
                user.getId(),
                user.getEmail(),
                new byte[]{1, 2, 3},
                new byte[12],
                "key-v1"
        );

        return outboxRepository.saveAndFlush(message);
    }

    private UUID claimMessage(
            EmailOutboxMessage message,
            Instant claimTime
    ) {
        return claimMessage(
                message,
                claimTime,
                claimTime.plusSeconds(60)
        );
    }

    private UUID claimMessage(
            EmailOutboxMessage message,
            Instant claimTime,
            Instant leaseUntil
    ) {
        List<ClaimedEmailOutboxMessage> claimed =
                claimService.claimAvailable(
                        1,
                        claimTime,
                        leaseUntil
                );

        assertEquals(1, claimed.size());
        assertEquals(message.getId(), claimed.get(0).id());

        return claimed.get(0).claimToken();
    }

    private void beginAttempt(
            UUID id,
            UUID claimToken,
            Instant now
    ) {
        assertTrue(
                attemptService.beginDeliveryAttempt(
                        id,
                        claimToken,
                        now
                ).isPresent()
        );
    }

    private String statusOf(UUID id) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM email_outbox WHERE id = ?",
                String.class,
                id
        );
    }

    private byte[] payloadCiphertextOf(UUID id) {
        return jdbcTemplate.queryForObject(
                "SELECT payload_ciphertext FROM email_outbox WHERE id = ?",
                byte[].class,
                id
        );
    }

    private byte[] payloadNonceOf(UUID id) {
        return jdbcTemplate.queryForObject(
                "SELECT payload_nonce FROM email_outbox WHERE id = ?",
                byte[].class,
                id
        );
    }

    private Instant sentAtOf(UUID id) {
        return jdbcTemplate.queryForObject(
                "SELECT sent_at FROM email_outbox WHERE id = ?",
                (rs, rowNum) -> {
                    var timestamp = rs.getTimestamp("sent_at");
                    return timestamp == null ? null : timestamp.toInstant();
                },
                id
        );
    }

    private Instant availableAtOf(UUID id) {
        return jdbcTemplate.queryForObject(
                "SELECT available_at FROM email_outbox WHERE id = ?",
                (rs, rowNum) -> rs.getTimestamp("available_at").toInstant(),
                id
        );
    }

    private String lastErrorOf(UUID id) {
        return jdbcTemplate.queryForObject(
                "SELECT last_error FROM email_outbox WHERE id = ?",
                String.class,
                id
        );
    }

    private Instant lockedAtOf(UUID id) {
        return jdbcTemplate.queryForObject(
                "SELECT locked_at FROM email_outbox WHERE id = ?",
                (rs, rowNum) -> {
                    var timestamp = rs.getTimestamp("locked_at");
                    return timestamp == null ? null : timestamp.toInstant();
                },
                id
        );
    }

    private Instant leaseUntilOf(UUID id) {
        return jdbcTemplate.queryForObject(
                "SELECT lease_until FROM email_outbox WHERE id = ?",
                (rs, rowNum) -> {
                    var timestamp = rs.getTimestamp("lease_until");
                    return timestamp == null ? null : timestamp.toInstant();
                },
                id
        );
    }

    private UUID claimTokenOf(UUID id) {
        return jdbcTemplate.queryForObject(
                "SELECT claim_token FROM email_outbox WHERE id = ?",
                UUID.class,
                id
        );
    }
}
