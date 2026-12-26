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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Testcontainers
class EmailOutboxClaimPostgresIntegrationTests {

    private static final String TEST_EVENT_TYPE = "TEST_EMAIL_OUTBOX_CLAIM";

    @Container
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:16-alpine")
                    .withDatabaseName("affiliateos_outbox_claim_test")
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
    void shouldClaimPendingMessageAndIncrementOnlyClaimCount() {

        EmailOutboxMessage message = createPendingMessage(
                Instant.now().minusSeconds(5)
        );

        Instant now = Instant.now();
        Instant leaseUntil = now.plusSeconds(60);

        List<ClaimedEmailOutboxMessage> claimed =
                claimService.claimAvailable(10, now, leaseUntil);

        assertTrue(
                claimed.stream().anyMatch(item -> item.id().equals(message.getId())),
                "Eligible pending message must be claimed"
        );

        assertEquals(
                "PROCESSING",
                statusOf(message.getId())
        );

        assertEquals(
                1,
                counterOf(message.getId(), "claim_count")
        );

        assertEquals(
                0,
                counterOf(message.getId(), "delivery_attempt_count"),
                "Claiming must not count as a provider delivery attempt"
        );

        assertNotNull(claimTokenOf(message.getId()));
        assertNotNull(leaseUntilOf(message.getId()));
    }

    @Test
    void shouldRespectClaimBatchSize() {

        EmailOutboxMessage first = createPendingMessage(
                Instant.now().minusSeconds(5)
        );
        EmailOutboxMessage second = createPendingMessage(
                Instant.now().minusSeconds(5)
        );
        EmailOutboxMessage third = createPendingMessage(
                Instant.now().minusSeconds(5)
        );

        List<ClaimedEmailOutboxMessage> claimed =
                claimService.claimAvailable(
                        2,
                        Instant.now(),
                        Instant.now().plusSeconds(60)
                );

        assertEquals(2, claimed.size());

        assertEquals(2, countProcessingMessages(
                List.of(first.getId(), second.getId(), third.getId())
        ));
    }

    @Test
    void shouldNotClaimMessageBeforeAvailableAt() {

        EmailOutboxMessage message = createPendingMessage(
                Instant.now().plusSeconds(300)
        );

        List<ClaimedEmailOutboxMessage> claimed =
                claimService.claimAvailable(
                        10,
                        Instant.now(),
                        Instant.now().plusSeconds(60)
                );

        assertTrue(
                claimed.stream().noneMatch(item -> item.id().equals(message.getId()))
        );

        assertEquals("PENDING", statusOf(message.getId()));
        assertEquals(0, counterOf(message.getId(), "claim_count"));
    }


    @Test
    void shouldNotReclaimProcessingMessageBeforeLeaseExpires() {

        EmailOutboxMessage message = createPendingMessage(
                Instant.now().minusSeconds(5)
        );

        Instant firstClaimTime = Instant.now();
        Instant firstLeaseUntil = firstClaimTime.plusSeconds(60);

        List<ClaimedEmailOutboxMessage> firstClaim =
                claimService.claimAvailable(
                        1,
                        firstClaimTime,
                        firstLeaseUntil
                );

        assertEquals(1, firstClaim.size());

        UUID originalClaimToken = firstClaim.get(0).claimToken();

        Instant secondClaimTime = firstClaimTime.plusSeconds(5);

        List<ClaimedEmailOutboxMessage> secondClaim =
                claimService.claimAvailable(
                        1,
                        secondClaimTime,
                        secondClaimTime.plusSeconds(60)
                );

        assertTrue(secondClaim.isEmpty());
        assertEquals("PROCESSING", statusOf(message.getId()));
        assertEquals(originalClaimToken, claimTokenOf(message.getId()));
        assertEquals(1, counterOf(message.getId(), "claim_count"));
    }

    @Test
    void shouldReclaimExpiredLeaseWithNewClaimToken() {

        EmailOutboxMessage message = createPendingMessage(
                Instant.now().minusSeconds(5)
        );

        Instant firstClaimTime = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        Instant firstLeaseUntil = firstClaimTime.plusSeconds(10);

        List<ClaimedEmailOutboxMessage> firstClaim =
                claimService.claimAvailable(
                        1,
                        firstClaimTime,
                        firstLeaseUntil
                );

        assertEquals(1, firstClaim.size());
        assertEquals(message.getId(), firstClaim.get(0).id());

        UUID originalClaimToken = firstClaim.get(0).claimToken();

        Instant reclaimTime = firstLeaseUntil.plusSeconds(1);
        Instant newLeaseUntil = reclaimTime.plusSeconds(60);

        List<ClaimedEmailOutboxMessage> reclaimed =
                claimService.claimAvailable(
                        1,
                        reclaimTime,
                        newLeaseUntil
                );

        assertEquals(1, reclaimed.size());
        assertEquals(message.getId(), reclaimed.get(0).id());
        assertNotEquals(originalClaimToken, reclaimed.get(0).claimToken());

        assertEquals("PROCESSING", statusOf(message.getId()));
        assertEquals(reclaimed.get(0).claimToken(), claimTokenOf(message.getId()));
        assertEquals(2, counterOf(message.getId(), "claim_count"));
        assertEquals(0, counterOf(message.getId(), "delivery_attempt_count"));
        assertEquals(
                newLeaseUntil.truncatedTo(java.time.temporal.ChronoUnit.MICROS),
                leaseUntilOf(message.getId())
        );
    }

    @Test
    void shouldNotClaimSameMessageTwiceAcrossConcurrentWorkers()
            throws Exception {

        EmailOutboxMessage message = createPendingMessage(
                Instant.now().minusSeconds(5)
        );

        Instant now = Instant.now();
        Instant leaseUntil = now.plusSeconds(60);

        ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try {
            Future<List<ClaimedEmailOutboxMessage>> firstWorker =
                    workers.submit(() -> {
                        ready.countDown();

                        if (!start.await(5, TimeUnit.SECONDS)) {
                            throw new IllegalStateException(
                                    "Timed out waiting for concurrent claim start"
                            );
                        }

                        return claimService.claimAvailable(
                                1,
                                now,
                                leaseUntil
                        );
                    });

            Future<List<ClaimedEmailOutboxMessage>> secondWorker =
                    workers.submit(() -> {
                        ready.countDown();

                        if (!start.await(5, TimeUnit.SECONDS)) {
                            throw new IllegalStateException(
                                    "Timed out waiting for concurrent claim start"
                            );
                        }

                        return claimService.claimAvailable(
                                1,
                                now,
                                leaseUntil
                        );
                    });

            assertTrue(
                    ready.await(5, TimeUnit.SECONDS),
                    "Both workers must be ready before claiming"
            );

            start.countDown();

            List<ClaimedEmailOutboxMessage> firstResult =
                    firstWorker.get(10, TimeUnit.SECONDS);

            List<ClaimedEmailOutboxMessage> secondResult =
                    secondWorker.get(10, TimeUnit.SECONDS);

            assertEquals(
                    1,
                    firstResult.size() + secondResult.size(),
                    "Exactly one worker must claim the eligible message"
            );

            assertEquals("PROCESSING", statusOf(message.getId()));
            assertEquals(1, counterOf(message.getId(), "claim_count"));
            assertEquals(0, counterOf(message.getId(), "delivery_attempt_count"));

        } finally {
            start.countDown();
            workers.shutdownNow();
            assertTrue(
                    workers.awaitTermination(10, TimeUnit.SECONDS),
                    "Concurrent workers must terminate"
            );
        }
    }

    private EmailOutboxMessage createPendingMessage(Instant availableAt) {

        UserAccount user = userRepository.saveAndFlush(
                new UserAccount(
                        "outbox-claim-" + UUID.randomUUID() + "@example.com",
                        "Outbox Claim Integration Test",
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

        EmailOutboxMessage saved = outboxRepository.saveAndFlush(message);

        jdbcTemplate.update(
                """
                UPDATE email_outbox
                SET available_at = ?
                WHERE id = ?
                """,
                Timestamp.from(availableAt),
                saved.getId()
        );

        return saved;
    }

    private String statusOf(UUID id) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM email_outbox WHERE id = ?",
                String.class,
                id
        );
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

    private UUID claimTokenOf(UUID id) {
        return jdbcTemplate.queryForObject(
                "SELECT claim_token FROM email_outbox WHERE id = ?",
                UUID.class,
                id
        );
    }

    private Instant leaseUntilOf(UUID id) {
        return jdbcTemplate.queryForObject(
                "SELECT lease_until FROM email_outbox WHERE id = ?",
                (rs, rowNum) -> rs.getTimestamp(1).toInstant(),
                id
        );
    }

    private int countProcessingMessages(List<UUID> ids) {
        return (int) ids.stream()
                .filter(id -> "PROCESSING".equals(statusOf(id)))
                .count();
    }
}
