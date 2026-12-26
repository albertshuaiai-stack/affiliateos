package com.affiliateos.backend.identity;

import com.affiliateos.backend.identity.application.EmailVerificationTokenGenerator;
import com.affiliateos.backend.identity.application.EmailVerificationTokenService;
import com.affiliateos.backend.identity.application.EmailVerificationService;
import com.affiliateos.backend.identity.application.InvalidEmailVerificationTokenException;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@Testcontainers
class EmailVerificationTokenPostgresIntegrationTests {

    @Container
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:16-alpine")
                    .withDatabaseName("affiliateos_email_test")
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
    private EmailVerificationTokenService tokenService;

    @Autowired
    private EmailVerificationService verificationService;

    @Autowired
    private EmailVerificationTokenGenerator tokenGenerator;

    @Test
    void shouldPersistOnlyTokenHashAndNeverPersistRawToken() {

        UserAccount user = createPendingUser();

        String rawToken = tokenService.createTokenForUser(user.getId());
        String tokenHash = tokenGenerator.hashToken(rawToken);

        assertNotEquals(rawToken, tokenHash);

        assertEquals(
                1,
                count(
                        """
                        SELECT COUNT(*)
                        FROM email_verification_tokens
                        WHERE user_id = ? AND token_hash = ?
                        """,
                        user.getId(),
                        tokenHash
                )
        );

        assertEquals(
                0,
                count(
                        """
                        SELECT COUNT(*)
                        FROM email_verification_tokens
                        WHERE user_id = ? AND token_hash = ?
                        """,
                        user.getId(),
                        rawToken
                ),
                "Raw verification token must never be persisted"
        );

        assertEquals(
                1,
                count(
                        """
                        SELECT COUNT(*)
                        FROM email_verification_tokens
                        WHERE user_id = ?
                          AND consumed_at IS NULL
                          AND revoked_at IS NULL
                          AND expires_at > CURRENT_TIMESTAMP
                        """,
                        user.getId()
                )
        );
    }

    @Test
    void shouldRevokePreviousOutstandingTokenIncludingExpiredToken() {

        UserAccount user = createPendingUser();

        String firstRawToken =
                tokenService.createTokenForUser(user.getId());

        String firstHash =
                tokenGenerator.hashToken(firstRawToken);

        int updatedRows = jdbcTemplate.update(
                """
                UPDATE email_verification_tokens
                SET created_at = CURRENT_TIMESTAMP - INTERVAL '2 hours',
                    expires_at = CURRENT_TIMESTAMP - INTERVAL '1 hour'
                WHERE token_hash = ?
                """,
                firstHash
        );

        assertEquals(1, updatedRows);

        assertTrue(booleanQuery(
                """
                SELECT expires_at < CURRENT_TIMESTAMP
                       AND revoked_at IS NULL
                       AND consumed_at IS NULL
                FROM email_verification_tokens
                WHERE token_hash = ?
                """,
                firstHash
        ));

        String secondRawToken =
                tokenService.createTokenForUser(user.getId());

        String secondHash =
                tokenGenerator.hashToken(secondRawToken);

        assertTrue(booleanQuery(
                """
                SELECT revoked_at IS NOT NULL
                FROM email_verification_tokens
                WHERE token_hash = ?
                """,
                firstHash
        ));

        assertTrue(booleanQuery(
                """
                SELECT revoked_at IS NULL
                       AND consumed_at IS NULL
                       AND expires_at > CURRENT_TIMESTAMP
                FROM email_verification_tokens
                WHERE token_hash = ?
                """,
                secondHash
        ));

        assertEquals(
                1,
                count(
                        """
                        SELECT COUNT(*)
                        FROM email_verification_tokens
                        WHERE user_id = ?
                          AND consumed_at IS NULL
                          AND revoked_at IS NULL
                        """,
                        user.getId()
                ),
                "Only the newly created token may remain outstanding"
        );
    }

    @Test
    void shouldRejectSecondOutstandingTokenAtDatabaseLevel() {

        UserAccount user = createPendingUser();

        tokenService.createTokenForUser(user.getId());

        String secondRawToken =
                tokenGenerator.generateToken();

        String secondHash =
                tokenGenerator.hashToken(secondRawToken);

        Instant now = Instant.now();

        assertThrows(
                DataIntegrityViolationException.class,
                () -> jdbcTemplate.update(
                        """
                        INSERT INTO email_verification_tokens (
                            id,
                            user_id,
                            token_hash,
                            created_at,
                            expires_at
                        )
                        VALUES (?, ?, ?, ?, ?)
                        """,
                        UUID.randomUUID(),
                        user.getId(),
                        secondHash,
                        java.sql.Timestamp.from(now),
                        java.sql.Timestamp.from(now.plusSeconds(3600))
                ),
                "The partial unique index must reject a second outstanding token"
        );

        assertEquals(
                1,
                count(
                        """
                        SELECT COUNT(*)
                        FROM email_verification_tokens
                        WHERE user_id = ?
                          AND consumed_at IS NULL
                          AND revoked_at IS NULL
                        """,
                        user.getId()
                )
        );
    }

    @Test
    void shouldRollbackPreviousTokenRevocationWhenNewInsertFails() {

        UserAccount user = createPendingUser();

        String firstRawToken =
                tokenService.createTokenForUser(user.getId());

        String firstHash =
                tokenGenerator.hashToken(firstRawToken);

        jdbcTemplate.execute("""
                CREATE OR REPLACE FUNCTION fail_email_verification_token_insert()
                RETURNS TRIGGER AS $$
                BEGIN
                    RAISE EXCEPTION 'Simulated email verification token insert failure'
                        USING ERRCODE = 'P0001';
                END;
                $$ LANGUAGE plpgsql
                """);

        jdbcTemplate.execute("""
                CREATE TRIGGER fail_email_verification_token_insert_trigger
                BEFORE INSERT ON email_verification_tokens
                FOR EACH ROW
                EXECUTE FUNCTION fail_email_verification_token_insert()
                """);

        try {
            assertThrows(
                    RuntimeException.class,
                    () -> tokenService.createTokenForUser(user.getId()),
                    "A failed token insert must abort the creation transaction"
            );
        } finally {
            jdbcTemplate.execute("""
                    DROP TRIGGER IF EXISTS
                    fail_email_verification_token_insert_trigger
                    ON email_verification_tokens
                    """);

            jdbcTemplate.execute("""
                    DROP FUNCTION IF EXISTS
                    fail_email_verification_token_insert()
                    """);
        }

        assertFalse(
                booleanQuery(
                        """
                        SELECT revoked_at IS NOT NULL
                        FROM email_verification_tokens
                        WHERE token_hash = ?
                        """,
                        firstHash
                ),
                "Previous token revocation must roll back with the failed insert"
        );

        assertEquals(
                1,
                count(
                        """
                        SELECT COUNT(*)
                        FROM email_verification_tokens
                        WHERE user_id = ?
                          AND consumed_at IS NULL
                          AND revoked_at IS NULL
                        """,
                        user.getId()
                ),
                "The original outstanding token must remain usable after rollback"
        );
    }

    @Test
    void shouldSerializeConcurrentTokenCreationForSameUser()
            throws Exception {

        UserAccount user = createPendingUser();

        int workerCount = 2;

        CountDownLatch ready = new CountDownLatch(workerCount);
        CountDownLatch start = new CountDownLatch(1);

        ExecutorService executor =
                Executors.newFixedThreadPool(workerCount);

        try {
            Future<String> first = executor.submit(() -> {
                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException(
                            "Timed out waiting for concurrent start"
                    );
                }

                return tokenService.createTokenForUser(user.getId());
            });

            Future<String> second = executor.submit(() -> {
                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException(
                            "Timed out waiting for concurrent start"
                    );
                }

                return tokenService.createTokenForUser(user.getId());
            });

            assertTrue(
                    ready.await(10, TimeUnit.SECONDS),
                    "Both workers must be ready before starting"
            );

            start.countDown();

            String firstRawToken = first.get(30, TimeUnit.SECONDS);
            String secondRawToken = second.get(30, TimeUnit.SECONDS);

            assertNotEquals(firstRawToken, secondRawToken);

        } finally {
            start.countDown();
            executor.shutdownNow();
            assertTrue(
                    executor.awaitTermination(10, TimeUnit.SECONDS),
                    "Concurrent test workers must terminate"
            );
        }

        assertEquals(
                2,
                count(
                        """
                        SELECT COUNT(*)
                        FROM email_verification_tokens
                        WHERE user_id = ?
                        """,
                        user.getId()
                ),
                "Both serialized requests should persist a token record"
        );

        assertEquals(
                1,
                count(
                        """
                        SELECT COUNT(*)
                        FROM email_verification_tokens
                        WHERE user_id = ?
                          AND consumed_at IS NULL
                          AND revoked_at IS NULL
                        """,
                        user.getId()
                ),
                "Only one outstanding token may remain after concurrent creation"
        );

        assertEquals(
                1,
                count(
                        """
                        SELECT COUNT(*)
                        FROM email_verification_tokens
                        WHERE user_id = ?
                          AND revoked_at IS NOT NULL
                        """,
                        user.getId()
                ),
                "The earlier token must be revoked by the serialized later request"
        );
    }


    @Test
    void shouldActivateUserAndConsumeVerificationToken() {

        UserAccount user = createPendingUser();

        String rawToken = tokenService.createTokenForUser(user.getId());
        String tokenHash = tokenGenerator.hashToken(rawToken);

        verificationService.verify(rawToken);

        assertTrue(booleanQuery(
                """
                SELECT status = 'ACTIVE'
                       AND email_verified_at IS NOT NULL
                FROM users
                WHERE id = ?
                """,
                user.getId()
        ));

        assertTrue(booleanQuery(
                """
                SELECT consumed_at IS NOT NULL
                       AND revoked_at IS NULL
                FROM email_verification_tokens
                WHERE token_hash = ?
                """,
                tokenHash
        ));
    }

    @Test
    void shouldRejectSecondVerificationOfConsumedToken() {

        UserAccount user = createPendingUser();

        String rawToken = tokenService.createTokenForUser(user.getId());
        String tokenHash = tokenGenerator.hashToken(rawToken);

        verificationService.verify(rawToken);

        assertThrows(
                InvalidEmailVerificationTokenException.class,
                () -> verificationService.verify(rawToken)
        );

        assertTrue(booleanQuery(
                """
                SELECT status = 'ACTIVE'
                       AND email_verified_at IS NOT NULL
                FROM users
                WHERE id = ?
                """,
                user.getId()
        ));

        assertEquals(
                1,
                count(
                        """
                        SELECT COUNT(*)
                        FROM email_verification_tokens
                        WHERE token_hash = ?
                          AND consumed_at IS NOT NULL
                        """,
                        tokenHash
                )
        );
    }

    @Test
    void shouldRejectExpiredTokenWithoutActivatingUser() {

        UserAccount user = createPendingUser();

        String rawToken = tokenService.createTokenForUser(user.getId());
        String tokenHash = tokenGenerator.hashToken(rawToken);

        jdbcTemplate.update(
                """
                UPDATE email_verification_tokens
                SET created_at = CURRENT_TIMESTAMP - INTERVAL '2 hours',
                    expires_at = CURRENT_TIMESTAMP - INTERVAL '1 hour'
                WHERE token_hash = ?
                """,
                tokenHash
        );

        assertThrows(
                InvalidEmailVerificationTokenException.class,
                () -> verificationService.verify(rawToken)
        );

        assertTrue(booleanQuery(
                """
                SELECT status = 'PENDING_VERIFICATION'
                       AND email_verified_at IS NULL
                FROM users
                WHERE id = ?
                """,
                user.getId()
        ));

        assertTrue(booleanQuery(
                """
                SELECT consumed_at IS NULL
                       AND revoked_at IS NULL
                FROM email_verification_tokens
                WHERE token_hash = ?
                """,
                tokenHash
        ));
    }

    @Test
    void shouldRejectRevokedTokenWithoutActivatingUser() {

        UserAccount user = createPendingUser();

        String rawToken = tokenService.createTokenForUser(user.getId());
        String tokenHash = tokenGenerator.hashToken(rawToken);

        jdbcTemplate.update(
                """
                UPDATE email_verification_tokens
                SET revoked_at = CURRENT_TIMESTAMP
                WHERE token_hash = ?
                """,
                tokenHash
        );

        assertThrows(
                InvalidEmailVerificationTokenException.class,
                () -> verificationService.verify(rawToken)
        );

        assertTrue(booleanQuery(
                """
                SELECT status = 'PENDING_VERIFICATION'
                       AND email_verified_at IS NULL
                FROM users
                WHERE id = ?
                """,
                user.getId()
        ));

        assertTrue(booleanQuery(
                """
                SELECT consumed_at IS NULL
                       AND revoked_at IS NOT NULL
                FROM email_verification_tokens
                WHERE token_hash = ?
                """,
                tokenHash
        ));
    }

    @Test
    void shouldNeverReactivateNonPendingAccount() {

        for (String status : new String[]{
                "ACTIVE",
                "LOCKED",
                "DISABLED",
                "DELETED"
        }) {
            UserAccount user = createPendingUser();

            String rawToken =
                    tokenService.createTokenForUser(user.getId());

            String tokenHash =
                    tokenGenerator.hashToken(rawToken);

            jdbcTemplate.update(
                    """
                    UPDATE users
                    SET status = ?,
                        email_verified_at =
                            CASE
                                WHEN ? = 'ACTIVE'
                                THEN CURRENT_TIMESTAMP
                                ELSE NULL
                            END,
                        deleted_at =
                            CASE
                                WHEN ? = 'DELETED'
                                THEN CURRENT_TIMESTAMP
                                ELSE NULL
                            END
                    WHERE id = ?
                    """,
                    status,
                    status,
                    status,
                    user.getId()
            );

            assertThrows(
                    InvalidEmailVerificationTokenException.class,
                    () -> verificationService.verify(rawToken),
                    "Account status " + status
                            + " must not be reactivated"
            );

            assertTrue(booleanQuery(
                    """
                    SELECT status = ?
                    FROM users
                    WHERE id = ?
                    """,
                    status,
                    user.getId()
            ));

            assertTrue(booleanQuery(
                    """
                    SELECT consumed_at IS NULL
                    FROM email_verification_tokens
                    WHERE token_hash = ?
                    """,
                    tokenHash
            ));
        }
    }

    @Test
    void shouldRollbackUserActivationWhenTokenConsumptionFails() {

        UserAccount user = createPendingUser();

        String rawToken = tokenService.createTokenForUser(user.getId());
        String tokenHash = tokenGenerator.hashToken(rawToken);

        jdbcTemplate.execute("""
                CREATE OR REPLACE FUNCTION
                fail_email_verification_token_consumption()
                RETURNS TRIGGER AS $$
                BEGIN
                    RAISE EXCEPTION
                        'Simulated email verification consumption failure'
                        USING ERRCODE = 'P0001';
                END;
                $$ LANGUAGE plpgsql
                """);

        jdbcTemplate.execute("""
                CREATE TRIGGER
                fail_email_verification_token_consumption_trigger
                BEFORE UPDATE ON email_verification_tokens
                FOR EACH ROW
                EXECUTE FUNCTION
                fail_email_verification_token_consumption()
                """);

        try {
            assertThrows(
                    RuntimeException.class,
                    () -> verificationService.verify(rawToken),
                    "Token persistence failure must abort verification"
            );
        } finally {
            jdbcTemplate.execute("""
                    DROP TRIGGER IF EXISTS
                    fail_email_verification_token_consumption_trigger
                    ON email_verification_tokens
                    """);

            jdbcTemplate.execute("""
                    DROP FUNCTION IF EXISTS
                    fail_email_verification_token_consumption()
                    """);
        }

        assertTrue(booleanQuery(
                """
                SELECT status = 'PENDING_VERIFICATION'
                       AND email_verified_at IS NULL
                FROM users
                WHERE id = ?
                """,
                user.getId()
        ));

        assertTrue(booleanQuery(
                """
                SELECT consumed_at IS NULL
                       AND revoked_at IS NULL
                FROM email_verification_tokens
                WHERE token_hash = ?
                """,
                tokenHash
        ));
    }

    @Test
    void shouldAllowOnlyOneConcurrentVerificationOfSameToken()
            throws Exception {

        UserAccount user = createPendingUser();

        String rawToken = tokenService.createTokenForUser(user.getId());
        String tokenHash = tokenGenerator.hashToken(rawToken);

        int workerCount = 2;

        CountDownLatch ready = new CountDownLatch(workerCount);
        CountDownLatch start = new CountDownLatch(1);

        ExecutorService executor =
                Executors.newFixedThreadPool(workerCount);

        try {
            Future<Boolean> first = executor.submit(() -> {
                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException(
                            "Timed out waiting for concurrent start"
                    );
                }

                try {
                    verificationService.verify(rawToken);
                    return true;
                } catch (InvalidEmailVerificationTokenException exception) {
                    return false;
                }
            });

            Future<Boolean> second = executor.submit(() -> {
                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException(
                            "Timed out waiting for concurrent start"
                    );
                }

                try {
                    verificationService.verify(rawToken);
                    return true;
                } catch (InvalidEmailVerificationTokenException exception) {
                    return false;
                }
            });

            assertTrue(
                    ready.await(10, TimeUnit.SECONDS),
                    "Both verification workers must be ready"
            );

            start.countDown();

            int successCount =
                    (first.get(30, TimeUnit.SECONDS) ? 1 : 0)
                    + (second.get(30, TimeUnit.SECONDS) ? 1 : 0);

            assertEquals(
                    1,
                    successCount,
                    "Exactly one concurrent verification may succeed"
            );

        } finally {
            start.countDown();
            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(10, TimeUnit.SECONDS),
                    "Concurrent verification workers must terminate"
            );
        }

        assertTrue(booleanQuery(
                """
                SELECT status = 'ACTIVE'
                       AND email_verified_at IS NOT NULL
                FROM users
                WHERE id = ?
                """,
                user.getId()
        ));

        assertEquals(
                1,
                count(
                        """
                        SELECT COUNT(*)
                        FROM email_verification_tokens
                        WHERE token_hash = ?
                          AND consumed_at IS NOT NULL
                          AND revoked_at IS NULL
                        """,
                        tokenHash
                )
        );
    }

    private UserAccount createPendingUser() {
        UserAccount user = new UserAccount(
                "email-verification-" + UUID.randomUUID() + "@example.com",
                "Email Verification Integration Test",
                "integration-test-password-hash"
        );

        return userRepository.saveAndFlush(user);
    }

    private int count(String sql, Object... args) {
        Integer result = jdbcTemplate.queryForObject(
                sql,
                Integer.class,
                args
        );

        return result == null ? 0 : result;
    }

    private boolean booleanQuery(String sql, Object... args) {
        Boolean result = jdbcTemplate.queryForObject(
                sql,
                Boolean.class,
                args
        );

        return Boolean.TRUE.equals(result);
    }
}
