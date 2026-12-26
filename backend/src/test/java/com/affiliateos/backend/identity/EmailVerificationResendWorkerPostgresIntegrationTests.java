package com.affiliateos.backend.identity;

import com.affiliateos.backend.identity.application.EmailOutboxPayloadEncryptor;
import com.affiliateos.backend.identity.application.EmailVerificationTokenGenerator;
import com.affiliateos.backend.identity.application.EmailVerificationTokenService;
import com.affiliateos.backend.identity.application.EmailVerificationResendWorker;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Testcontainers
class EmailVerificationResendWorkerPostgresIntegrationTests {

    @Container
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:16-alpine")
                    .withDatabaseName("affiliateos_resend_test")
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
    private EmailVerificationResendWorker resendWorker;

    @Autowired
    private EmailVerificationTokenService tokenService;

    @Autowired
    private EmailVerificationTokenGenerator tokenGenerator;

    @Autowired
    private EmailOutboxPayloadEncryptor payloadEncryptor;

    @Test
    void shouldCreateHashedTokenAndEncryptedOutboxForPendingUser() {

        UserAccount user = createPendingUser();

        String suppliedEmail =
                "  " + user.getEmail().toUpperCase(Locale.ROOT) + "  ";

        resendWorker.resendForPendingAccount(suppliedEmail);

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

        assertEquals(
                1,
                count(
                        """
                        SELECT COUNT(*)
                        FROM email_outbox
                        WHERE aggregate_id = ?
                          AND event_type = 'EMAIL_VERIFICATION_REQUESTED'
                          AND recipient_email = ?
                          AND status = 'PENDING'
                        """,
                        user.getId(),
                        user.getEmail()
                )
        );

        OutboxRow outbox = loadOutbox(user.getId());

        assertNotNull(outbox);
        assertEquals(user.getId(), outbox.aggregateId());

        byte[] plaintext = payloadEncryptor.decrypt(
                outbox.id(),
                user.getId(),
                outbox.ciphertext(),
                outbox.nonce(),
                outbox.keyVersion()
        );

        try {
            String payload = new String(
                    plaintext,
                    StandardCharsets.UTF_8
            );

            assertTrue(payload.contains("\"schemaVersion\":1"));
            assertTrue(payload.contains(
                    "\"userId\":\"" + user.getId() + "\""
            ));

            Matcher matcher = Pattern.compile(
                    "\"verificationToken\"\\s*:\\s*\"([A-Za-z0-9_-]+)\""
            ).matcher(payload);

            assertTrue(
                    matcher.find(),
                    "Decrypted outbox payload must contain a verification token"
            );

            String rawToken = matcher.group(1);
            String expectedHash = tokenGenerator.hashToken(rawToken);

            assertEquals(
                    1,
                    count(
                            """
                            SELECT COUNT(*)
                            FROM email_verification_tokens
                            WHERE user_id = ?
                              AND token_hash = ?
                              AND revoked_at IS NULL
                              AND consumed_at IS NULL
                            """,
                            user.getId(),
                            expectedHash
                    ),
                    "Database must contain the token hash, not the raw token"
            );

            assertEquals(
                    0,
                    count(
                            """
                            SELECT COUNT(*)
                            FROM email_verification_tokens
                            WHERE user_id = ?
                              AND token_hash = ?
                            """,
                            user.getId(),
                            rawToken
                    ),
                    "Raw verification token must never be persisted"
            );

            assertThrows(
                    IllegalArgumentException.class,
                    () -> payloadEncryptor.decrypt(
                            UUID.randomUUID(),
                            user.getId(),
                            outbox.ciphertext(),
                            outbox.nonce(),
                            outbox.keyVersion()
                    ),
                    "Outbox ID must be authenticated as associated data"
            );

            assertThrows(
                    IllegalArgumentException.class,
                    () -> payloadEncryptor.decrypt(
                            outbox.id(),
                            UUID.randomUUID(),
                            outbox.ciphertext(),
                            outbox.nonce(),
                            outbox.keyVersion()
                    ),
                    "User ID must be authenticated as associated data"
            );

        } finally {
            java.util.Arrays.fill(plaintext, (byte) 0);
        }
    }

    @Test
    void shouldNotCreateTokenOrOutboxForUnknownEmail() {

        int tokensBefore =
                count("SELECT COUNT(*) FROM email_verification_tokens");

        int outboxBefore =
                count("SELECT COUNT(*) FROM email_outbox");

        String unknownEmail =
                "missing-" + UUID.randomUUID() + "@example.com";

        resendWorker.resendForPendingAccount(unknownEmail);

        assertEquals(
                tokensBefore,
                count("SELECT COUNT(*) FROM email_verification_tokens"),
                "Unknown email must not create a verification token"
        );

        assertEquals(
                outboxBefore,
                count("SELECT COUNT(*) FROM email_outbox"),
                "Unknown email must not create an outbox message"
        );
    }

    @Test
    void shouldNotResendForActiveAccount() {

        UserAccount user = createPendingUser();

        user.markEmailVerified();
        userRepository.saveAndFlush(user);

        assertNoResend(user);
    }

    @Test
    void shouldNotResendForLockedAccount() {

        UserAccount user = createPendingUser();

        user.lock();
        userRepository.saveAndFlush(user);

        assertNoResend(user);
    }

    @Test
    void shouldNotResendForDisabledAccount() {

        UserAccount user = createPendingUser();

        user.disable();
        userRepository.saveAndFlush(user);

        assertNoResend(user);
    }

    @Test
    void shouldNotResendForDeletedAccount() {

        UserAccount user = createPendingUser();

        user.markDeleted();
        userRepository.saveAndFlush(user);

        assertNoResend(user);
    }

    @Test
    void shouldRollbackTokenChangesWhenOutboxInsertFails() {

        UserAccount user = createPendingUser();

        String previousRawToken =
                tokenService.createTokenForUser(user.getId());

        String previousHash =
                tokenGenerator.hashToken(previousRawToken);

        jdbcTemplate.execute("""
                CREATE OR REPLACE FUNCTION fail_email_outbox_insert()
                RETURNS TRIGGER AS $$
                BEGIN
                    RAISE EXCEPTION 'Simulated email outbox insert failure'
                        USING ERRCODE = 'P0001';
                END;
                $$ LANGUAGE plpgsql
                """);

        jdbcTemplate.execute("""
                CREATE TRIGGER fail_email_outbox_insert_trigger
                BEFORE INSERT ON email_outbox
                FOR EACH ROW
                EXECUTE FUNCTION fail_email_outbox_insert()
                """);

        try {
            assertThrows(
                    RuntimeException.class,
                    () -> resendWorker.resendForPendingAccount(
                            user.getEmail()
                    ),
                    "Outbox insertion failure must abort the resend transaction"
            );

        } finally {
            jdbcTemplate.execute("""
                    DROP TRIGGER IF EXISTS
                    fail_email_outbox_insert_trigger
                    ON email_outbox
                    """);

            jdbcTemplate.execute("""
                    DROP FUNCTION IF EXISTS fail_email_outbox_insert()
                    """);
        }

        assertTrue(
                booleanQuery(
                        """
                        SELECT revoked_at IS NULL
                        FROM email_verification_tokens
                        WHERE user_id = ? AND token_hash = ?
                        """,
                        user.getId(),
                        previousHash
                ),
                "Previous token must remain usable after transaction rollback"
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
                "Failed resend must not leave a replacement token"
        );

        assertEquals(
                0,
                count(
                        """
                        SELECT COUNT(*)
                        FROM email_outbox
                        WHERE aggregate_id = ?
                        """,
                        user.getId()
                ),
                "Failed resend must not leave an outbox message"
        );
    }

    private void assertNoResend(UserAccount user) {

        resendWorker.resendForPendingAccount(user.getEmail());

        assertEquals(
                0,
                count(
                        """
                        SELECT COUNT(*)
                        FROM email_verification_tokens
                        WHERE user_id = ?
                        """,
                        user.getId()
                ),
                "Non-pending account must not receive a verification token"
        );

        assertEquals(
                0,
                count(
                        """
                        SELECT COUNT(*)
                        FROM email_outbox
                        WHERE aggregate_id = ?
                        """,
                        user.getId()
                ),
                "Non-pending account must not receive an outbox message"
        );
    }

    private UserAccount createPendingUser() {

        UserAccount user = new UserAccount(
                "email-resend-" + UUID.randomUUID() + "@example.com",
                "Email Resend Integration Test",
                "integration-test-password-hash"
        );

        return userRepository.saveAndFlush(user);
    }

    private OutboxRow loadOutbox(UUID userId) {

        return jdbcTemplate.queryForObject(
                """
                SELECT id,
                       aggregate_id,
                       payload_ciphertext,
                       payload_nonce,
                       encryption_key_version
                FROM email_outbox
                WHERE aggregate_id = ?
                  AND event_type = 'EMAIL_VERIFICATION_REQUESTED'
                """,
                (rs, rowNum) -> new OutboxRow(
                        rs.getObject("id", UUID.class),
                        rs.getObject("aggregate_id", UUID.class),
                        rs.getBytes("payload_ciphertext"),
                        rs.getBytes("payload_nonce"),
                        rs.getString("encryption_key_version")
                ),
                userId
        );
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

    private record OutboxRow(
            UUID id,
            UUID aggregateId,
            byte[] ciphertext,
            byte[] nonce,
            String keyVersion
    ) {
    }
}
