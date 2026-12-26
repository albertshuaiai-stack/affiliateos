package com.affiliateos.backend.identity;

import com.affiliateos.backend.identity.application.ClaimedEmailOutboxMessage;
import com.affiliateos.backend.identity.application.EmailOutboxClaimService;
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

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Testcontainers
class EmailOutboxDeliveryAttemptPostgresIntegrationTests {

    private static final String TEST_EVENT_TYPE =
            "TEST_EMAIL_OUTBOX_DELIVERY_ATTEMPT";

    @Container
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:16-alpine")
                    .withDatabaseName("affiliateos_outbox_delivery_test")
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

    @BeforeEach
    void cleanUpOwnTestMessages() {
        jdbcTemplate.update(
                "DELETE FROM email_outbox WHERE event_type = ?",
                TEST_EVENT_TYPE
        );
    }

    @Test
    void shouldIncrementDeliveryAttemptForCurrentClaimOwner() {
        EmailOutboxMessage message = createPendingMessage();

        Instant claimTime = Instant.now();
        UUID claimToken = claimMessage(message, claimTime);

        int attemptCount = beginAttempt(
                message.getId(),
                claimToken,
                claimTime.plusSeconds(1)
        );

        assertEquals(1, attemptCount);
        assertEquals(1, deliveryAttemptCountOf(message.getId()));
        assertEquals("PROCESSING", statusOf(message.getId()));
        assertEquals(claimToken, claimTokenOf(message.getId()));
    }

    @Test
    void shouldIncrementDeliveryAttemptCountForEachAuthorizedAttempt() {
        EmailOutboxMessage message = createPendingMessage();

        Instant claimTime = Instant.now();
        UUID claimToken = claimMessage(message, claimTime);

        assertEquals(
                1,
                beginAttempt(
                        message.getId(),
                        claimToken,
                        claimTime.plusSeconds(1)
                )
        );

        assertEquals(
                2,
                beginAttempt(
                        message.getId(),
                        claimToken,
                        claimTime.plusSeconds(2)
                )
        );

        assertEquals(2, deliveryAttemptCountOf(message.getId()));
        assertEquals(1, claimCountOf(message.getId()));
    }

    @Test
    void shouldRejectAttemptWithWrongClaimToken() {
        EmailOutboxMessage message = createPendingMessage();

        Instant claimTime = Instant.now();
        claimMessage(message, claimTime);

        assertAttemptRejected(
                message.getId(),
                UUID.randomUUID(),
                claimTime.plusSeconds(1)
        );

        assertEquals(0, deliveryAttemptCountOf(message.getId()));
        assertEquals("PROCESSING", statusOf(message.getId()));
    }

    @Test
    void shouldRejectAttemptAfterLeaseExpires() {
        EmailOutboxMessage message = createPendingMessage();

        Instant claimTime = Instant.now();
        Instant leaseUntil = claimTime.plusSeconds(10);

        UUID claimToken = claimMessage(
                message,
                claimTime,
                leaseUntil
        );

        assertAttemptRejected(
                message.getId(),
                claimToken,
                leaseUntil
        );

        assertEquals(0, deliveryAttemptCountOf(message.getId()));
        assertEquals("PROCESSING", statusOf(message.getId()));
    }

    @Test
    void oldWorkerMustNotBeginAttemptAfterMessageIsReclaimed() {
        EmailOutboxMessage message = createPendingMessage();

        Instant firstClaimTime = Instant.now();
        Instant firstLeaseUntil = firstClaimTime.plusSeconds(10);

        UUID oldClaimToken = claimMessage(
                message,
                firstClaimTime,
                firstLeaseUntil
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

        assertAttemptRejected(
                message.getId(),
                oldClaimToken,
                reclaimTime.plusSeconds(1)
        );

        assertEquals(
                1,
                beginAttempt(
                        message.getId(),
                        newClaimToken,
                        reclaimTime.plusSeconds(1)
                )
        );

        assertEquals(1, deliveryAttemptCountOf(message.getId()));
        assertEquals(2, claimCountOf(message.getId()));
        assertEquals(newClaimToken, claimTokenOf(message.getId()));
    }

    private EmailOutboxMessage createPendingMessage() {
        UserAccount user = userRepository.saveAndFlush(
                new UserAccount(
                        "outbox-delivery-" + UUID.randomUUID() + "@example.com",
                        "Outbox Delivery Integration Test",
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

    private int beginAttempt(
            UUID id,
            UUID claimToken,
            Instant now
    ) {
        // The production service will be introduced after these tests.
        // This method intentionally defines the expected service contract.
        return deliveryAttemptService().beginDeliveryAttempt(
                id,
                claimToken,
                now
        ).orElseThrow(
                () -> new AssertionError(
                        "Current claim owner should be allowed to begin delivery"
                )
        );
    }

    private void assertAttemptRejected(
            UUID id,
            UUID claimToken,
            Instant now
    ) {
        assertTrue(
                deliveryAttemptService().beginDeliveryAttempt(
                        id,
                        claimToken,
                        now
                ).isEmpty(),
                "Invalid or expired claim must not begin a delivery attempt"
        );
    }

    private com.affiliateos.backend.identity.application.EmailOutboxDeliveryAttemptService
    deliveryAttemptService() {
        return applicationContext.getBean(
                com.affiliateos.backend.identity.application.EmailOutboxDeliveryAttemptService.class
        );
    }

    @Autowired
    private org.springframework.context.ApplicationContext applicationContext;

    private int deliveryAttemptCountOf(UUID id) {
        return counterOf(id, "delivery_attempt_count");
    }

    private int claimCountOf(UUID id) {
        return counterOf(id, "claim_count");
    }

    private int counterOf(UUID id, String column) {
        if (!"claim_count".equals(column)
                && !"delivery_attempt_count".equals(column)) {
            throw new IllegalArgumentException("Unsupported counter column");
        }

        Integer value = jdbcTemplate.queryForObject(
                "SELECT " + column + " FROM email_outbox WHERE id = ?",
                Integer.class,
                id
        );

        return value == null ? 0 : value;
    }

    private String statusOf(UUID id) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM email_outbox WHERE id = ?",
                String.class,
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
