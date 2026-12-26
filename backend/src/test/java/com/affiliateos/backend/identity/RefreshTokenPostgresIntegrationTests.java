package com.affiliateos.backend.identity;

import com.affiliateos.backend.identity.application.InvalidRefreshTokenException;
import com.affiliateos.backend.identity.application.RefreshTokenGenerator;
import com.affiliateos.backend.identity.application.RefreshTokenLogoutService;
import com.affiliateos.backend.identity.application.RefreshTokenRotationService;
import com.affiliateos.backend.identity.application.RefreshTokenRotationService.Outcome;
import com.affiliateos.backend.identity.domain.UserStatus;
import com.affiliateos.backend.identity.application.RefreshTokenService;
import com.affiliateos.backend.identity.domain.RefreshSession;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.RefreshSessionRepository;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.identity.web.RefreshTokenResponse;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.hibernate.exception.ConstraintViolationException;
import com.affiliateos.backend.identity.web.UserRegistrationRequest;
import com.affiliateos.backend.identity.application.UserRegistrationService;
import com.affiliateos.backend.identity.application.EmailOutboxPayloadEncryptor;
import com.affiliateos.backend.identity.application.EmailVerificationTokenGenerator;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import com.affiliateos.backend.platform.security.JwtTokenConstants;
import com.affiliateos.backend.identity.web.UserLoginResponse;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.crypto.password.PasswordEncoder;
import com.affiliateos.backend.identity.web.UserLoginRequest;
import com.affiliateos.backend.identity.application.UserLoginService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Instant;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.UUID;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class RefreshTokenPostgresIntegrationTests {

    @Container
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:16-alpine")
                    .withDatabaseName("affiliateos_test")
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
    private MockMvc mockMvc;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private RefreshSessionRepository refreshSessionRepository;

    @Autowired
    private RefreshTokenGenerator refreshTokenGenerator;

    @Autowired
    private UserLoginService userLoginService;

    @Autowired
    private UserRegistrationService userRegistrationService;

    @MockitoSpyBean
    private EmailOutboxPayloadEncryptor emailOutboxPayloadEncryptor;

    @Autowired
    private EmailVerificationTokenGenerator emailVerificationTokenGenerator;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtDecoder jwtDecoder;

    @Autowired
    private RefreshTokenService refreshTokenService;

    @Autowired
    private RefreshTokenRotationService refreshTokenRotationService;

    @Autowired
    private RefreshTokenLogoutService refreshTokenLogoutService;

    @ParameterizedTest
    @EnumSource(
            value = UserStatus.class,
            names = {
                    "PENDING_VERIFICATION",
                    "LOCKED",
                    "DISABLED",
                    "DELETED"
            }
    )
    void shouldImmediatelyRejectPreviouslyIssuedAccessTokenWhenUserBecomesInactive(
            UserStatus inactiveStatus
    ) throws Exception {

        String email =
                "access-token-status-" + UUID.randomUUID() + "@example.com";
        String rawPassword = "Integration-Test-Password-2026!";

        UserAccount user = userAccountRepository.saveAndFlush(
                verifiedUser(
                        email,
                        "Access Token Status Integration Test",
                        passwordEncoder.encode(rawPassword)
                )
        );

        UserLoginResponse loginResponse = userLoginService.login(
                new UserLoginRequest(email, rawPassword)
        );

        String accessToken = loginResponse.accessToken();

        // The newly issued token must authenticate an ACTIVE user.
        mockMvc.perform(
                get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + accessToken)
        ).andExpect(status().isOk());

        // Change the persisted account status without issuing another token.
        setUserStatus(user, inactiveStatus);

        // The exact same previously issued token must now be rejected.
        mockMvc.perform(
                get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + accessToken)
        ).andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectExpiredRefreshTokenWithoutConsumingOrRevokingSession() {
        UserAccount user = createUser();
        UUID familyId = UUID.randomUUID();

        String rootRawToken = refreshTokenGenerator.generateToken();
        String rootHash = refreshTokenGenerator.hashToken(rootRawToken);

        RefreshSession rootSession = new RefreshSession(
                user,
                familyId,
                rootHash,
                Instant.now().plusSeconds(30L * 24 * 60 * 60),
                null,
                "integration-test-root",
                "JUnit"
        );

        refreshSessionRepository.saveAndFlush(rootSession);

        String expiredRawToken = refreshTokenGenerator.generateToken();
        String expiredHash =
                refreshTokenGenerator.hashToken(expiredRawToken);

        RefreshSession expiredChild = new RefreshSession(
                user,
                familyId,
                expiredHash,
                Instant.now().plusSeconds(30L * 24 * 60 * 60),
                rootSession,
                "integration-test-expired-child",
                "JUnit"
        );

        refreshSessionRepository.saveAndFlush(expiredChild);

        String activeRawToken = refreshTokenGenerator.generateToken();
        String activeHash =
                refreshTokenGenerator.hashToken(activeRawToken);

        RefreshSession activeChild = new RefreshSession(
                user,
                familyId,
                activeHash,
                Instant.now().plusSeconds(30L * 24 * 60 * 60),
                rootSession,
                "integration-test-active-child",
                "JUnit"
        );

        refreshSessionRepository.saveAndFlush(activeChild);

        int updatedRows = jdbcTemplate.update(
                "UPDATE refresh_sessions SET created_at = ?, expires_at = ? WHERE token_hash = ?",
                java.sql.Timestamp.from(Instant.now().minusSeconds(120)),
                java.sql.Timestamp.from(Instant.now().minusSeconds(60)),
                expiredHash
        );
        assertEquals(1, updatedRows);

        assertThrows(
                InvalidRefreshTokenException.class,
                () -> refreshTokenService.refresh(expiredRawToken)
        );

        assertEquals(
                3,
                countQuery(
                        "SELECT COUNT(*) FROM refresh_sessions WHERE family_id = ?",
                        familyId
                ),
                "Expired token rejection must not create a replacement session"
        );

        assertEquals(
                0,
                countQuery(
                        "SELECT COUNT(*) FROM refresh_sessions "
                                + "WHERE family_id = ? "
                                + "AND (consumed_at IS NOT NULL OR revoked_at IS NOT NULL)",
                        familyId
                ),
                "An expired child must not consume or revoke any session in its family"
        );

        assertTrue(booleanQuery(
                "SELECT consumed_at IS NULL AND revoked_at IS NULL "
                        + "AND expires_at < CURRENT_TIMESTAMP "
                        + "FROM refresh_sessions WHERE token_hash = ?",
                expiredHash
        ));

        assertTrue(booleanQuery(
                "SELECT consumed_at IS NULL AND revoked_at IS NULL "
                        + "AND expires_at > CURRENT_TIMESTAMP "
                        + "FROM refresh_sessions WHERE token_hash = ?",
                rootHash
        ));

        assertTrue(booleanQuery(
                "SELECT consumed_at IS NULL AND revoked_at IS NULL "
                        + "AND expires_at > CURRENT_TIMESTAMP "
                        + "FROM refresh_sessions WHERE token_hash = ?",
                activeHash
        ));

        assertEquals(
                2,
                countQuery(
                        "SELECT COUNT(*) FROM refresh_sessions "
                                + "WHERE family_id = ? AND parent_session_id IS NOT NULL",
                        familyId
                ),
                "Both child sessions must remain attached to the original root"
        );
    }

    @Test
    void shouldRunFlywayMigrationsAgainstPostgres() {
        String databaseProduct = jdbcTemplate.execute(
                (org.springframework.jdbc.core.ConnectionCallback<String>)
                        connection -> connection.getMetaData().getDatabaseProductName()
        );

        String refreshSessionsTable = jdbcTemplate.queryForObject(
                "SELECT to_regclass('public.refresh_sessions')",
                String.class
        );

        assertEquals("PostgreSQL", databaseProduct);
        assertEquals("refresh_sessions", refreshSessionsTable);
    }

    @Test
    void shouldHaveAllExpectedFlywayMigrationsApplied() {
        Integer migrationCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE success = TRUE",
                Integer.class
        );

        assertTrue(
                migrationCount != null && migrationCount >= 5,
                "Expected at least five successful Flyway migrations"
        );
    }

    @Test
    void shouldRotateRefreshTokenAndPersistOnlyItsHash() {
        UserAccount user = createUser();
        UUID familyId = UUID.randomUUID();
        String originalRawToken = createSession(user, familyId);

        RefreshTokenResponse response =
                refreshTokenService.refresh(originalRawToken);

        assertNotNull(response.accessToken());
        assertEquals("Bearer", response.tokenType());
        assertEquals(600, response.expiresIn());
        assertEquals(30L * 24 * 60 * 60, response.refreshExpiresIn());
        assertNotEquals(originalRawToken, response.refreshToken());

        String originalHash =
                refreshTokenGenerator.hashToken(originalRawToken);
        String replacementHash =
                refreshTokenGenerator.hashToken(response.refreshToken());

        assertTrue(booleanQuery(
                "SELECT consumed_at IS NOT NULL FROM refresh_sessions WHERE token_hash = ?",
                originalHash
        ));

        assertTrue(booleanQuery(
                "SELECT EXISTS (SELECT 1 FROM refresh_sessions WHERE token_hash = ? AND family_id = ?)",
                replacementHash,
                familyId
        ));


        assertTrue(
                booleanQuery(
                        """
                        SELECT
                            old_session.replaced_by_session_id = new_session.id
                            AND new_session.parent_session_id = old_session.id
                        FROM refresh_sessions old_session
                        JOIN refresh_sessions new_session
                          ON new_session.token_hash = ?
                        WHERE old_session.token_hash = ?
                        """,
                        replacementHash,
                        originalHash
                ),
                "Old and replacement sessions must reference each other correctly"
        );

        assertEquals(
                2,
                countQuery(
                        "SELECT COUNT(*) FROM refresh_sessions WHERE family_id = ?",
                        familyId
                )
        );

        assertEquals(
                0,
                countQuery(
                        "SELECT COUNT(*) FROM refresh_sessions WHERE token_hash = ?",
                        originalRawToken
                ),
                "Raw refresh token must never be stored in the database"
        );
    }

    @Test
    void shouldRollbackReplacementWhenOldSessionUpdateFails() {
        UserAccount user = createUser();
        UUID familyId = UUID.randomUUID();
        String originalRawToken = createSession(user, familyId);

        String originalHash =
                refreshTokenGenerator.hashToken(originalRawToken);

        jdbcTemplate.execute("""
                CREATE OR REPLACE FUNCTION fail_refresh_session_consumption()
                RETURNS TRIGGER AS $$
                BEGIN
                    IF OLD.consumed_at IS NULL
                       AND NEW.consumed_at IS NOT NULL THEN
                        RAISE EXCEPTION 'Simulated refresh session update failure'
                            USING ERRCODE = 'P0001';
                    END IF;

                    RETURN NEW;
                END;
                $$ LANGUAGE plpgsql
                """);

        jdbcTemplate.execute("""
                CREATE TRIGGER fail_refresh_session_consumption_trigger
                BEFORE UPDATE ON refresh_sessions
                FOR EACH ROW
                EXECUTE FUNCTION fail_refresh_session_consumption()
                """);

        try {
            assertThrows(
                    RuntimeException.class,
                    () -> refreshTokenService.refresh(originalRawToken),
                    "Database failure must abort the rotation transaction"
            );
        } finally {
            jdbcTemplate.execute("""
                    DROP TRIGGER IF EXISTS
                    fail_refresh_session_consumption_trigger
                    ON refresh_sessions
                    """);

            jdbcTemplate.execute("""
                    DROP FUNCTION IF EXISTS
                    fail_refresh_session_consumption()
                    """);
        }

        assertEquals(
                1,
                countQuery(
                        "SELECT COUNT(*) FROM refresh_sessions WHERE family_id = ?",
                        familyId
                ),
                "Replacement session must be rolled back"
        );

        assertFalse(
                booleanQuery(
                        """
                        SELECT consumed_at IS NOT NULL
                        FROM refresh_sessions
                        WHERE token_hash = ?
                        """,
                        originalHash
                ),
                "Original session must remain unconsumed after rollback"
        );

        assertFalse(
                booleanQuery(
                        """
                        SELECT replaced_by_session_id IS NOT NULL
                        FROM refresh_sessions
                        WHERE token_hash = ?
                        """,
                        originalHash
                ),
                "Original session must not reference a rolled-back replacement"
        );
    }

    @Test
    void shouldRollbackReplayRevocationWhenDatabaseUpdateFails() {
        UserAccount user = createUser();
        UUID familyId = UUID.randomUUID();
        String originalRawToken = createSession(user, familyId);

        RefreshTokenResponse firstResponse =
                refreshTokenService.refresh(originalRawToken);

        assertNotNull(firstResponse.refreshToken());

        assertEquals(
                2,
                countQuery(
                        "SELECT COUNT(*) FROM refresh_sessions WHERE family_id = ?",
                        familyId
                )
        );

        jdbcTemplate.execute("""
                CREATE OR REPLACE FUNCTION fail_refresh_family_revocation()
                RETURNS TRIGGER AS $$
                BEGIN
                    IF OLD.revoked_at IS NULL
                       AND NEW.revoked_at IS NOT NULL THEN
                        RAISE EXCEPTION 'Simulated refresh family revocation failure'
                            USING ERRCODE = 'P0001';
                    END IF;
                    RETURN NEW;
                END;
                $$ LANGUAGE plpgsql
                """);

        jdbcTemplate.execute("""
                CREATE TRIGGER fail_refresh_family_revocation_trigger
                BEFORE UPDATE ON refresh_sessions
                FOR EACH ROW
                EXECUTE FUNCTION fail_refresh_family_revocation()
                """);

        try {
            assertThrows(
                    RuntimeException.class,
                    () -> refreshTokenService.refresh(originalRawToken),
                    "Database failure during replay revocation must propagate"
            );
        } finally {
            jdbcTemplate.execute("""
                    DROP TRIGGER IF EXISTS
                    fail_refresh_family_revocation_trigger
                    ON refresh_sessions
                    """);

            jdbcTemplate.execute("""
                    DROP FUNCTION IF EXISTS
                    fail_refresh_family_revocation()
                    """);
        }

        assertEquals(
                0,
                countQuery(
                        """
                        SELECT COUNT(*) FROM refresh_sessions
                        WHERE family_id = ? AND revoked_at IS NOT NULL
                        """,
                        familyId
                ),
                "Failed family revocation must roll back completely"
        );

        assertEquals(
                2,
                countQuery(
                        """
                        SELECT COUNT(*) FROM refresh_sessions
                        WHERE family_id = ? AND revoked_at IS NULL
                        """,
                        familyId
                ),
                "Both sessions must remain unrevoked after rollback"
        );

        assertThrows(
                InvalidRefreshTokenException.class,
                () -> refreshTokenService.refresh(originalRawToken)
        );

        assertEquals(
                2,
                countQuery(
                        """
                        SELECT COUNT(*) FROM refresh_sessions
                        WHERE family_id = ? AND revoked_at IS NOT NULL
                        """,
                        familyId
                ),
                "Successful replay handling must revoke the entire family"
        );

        assertThrows(
                InvalidRefreshTokenException.class,
                () -> refreshTokenService.refresh(firstResponse.refreshToken())
        );
    }

    @Test
    void shouldClassifyInactiveUsersSeparatelyAndKeepPublicRefreshFailureGeneric() {
        UserStatus[] inactiveStatuses = {
                UserStatus.PENDING_VERIFICATION,
                UserStatus.LOCKED,
                UserStatus.DISABLED,
                UserStatus.DELETED
        };

        for (UserStatus status : inactiveStatuses) {
            UserAccount rotationUser = createUser();
            setUserStatus(rotationUser, status);

            UUID rotationFamilyId = UUID.randomUUID();
            String rotationRawToken =
                    createSession(rotationUser, rotationFamilyId);

            RefreshTokenRotationService.RotationResult rotationResult =
                    refreshTokenRotationService.rotate(rotationRawToken);

            assertEquals(
                    Outcome.INACTIVE_USER,
                    rotationResult.outcome(),
                    "Internal outcome must be INACTIVE_USER for " + status
            );
            assertEquals(rotationFamilyId, rotationResult.familyId());
            assertEquals(
                    1,
                    countQuery(
                            "SELECT COUNT(*) FROM refresh_sessions "
                                    + "WHERE family_id = ? AND revoked_at IS NOT NULL",
                            rotationFamilyId
                    ),
                    "Inactive user must have the token family revoked: " + status
            );

            UserAccount apiUser = createUser();
            setUserStatus(apiUser, status);

            UUID apiFamilyId = UUID.randomUUID();
            String apiRawToken = createSession(apiUser, apiFamilyId);

            assertThrows(
                    InvalidRefreshTokenException.class,
                    () -> refreshTokenService.refresh(apiRawToken),
                    "Public API must keep failure generic for " + status
            );

            assertEquals(
                    1,
                    countQuery(
                            "SELECT COUNT(*) FROM refresh_sessions "
                                    + "WHERE family_id = ? AND revoked_at IS NOT NULL",
                            apiFamilyId
                    ),
                    "Public refresh must revoke the token family: " + status
            );
        }
    }

    @Test
    void shouldRevokeEntireFamilyWhenConsumedTokenIsReplayed() {
        UserAccount user = createUser();
        UUID familyId = UUID.randomUUID();
        String originalRawToken = createSession(user, familyId);

        RefreshTokenResponse firstResponse =
                refreshTokenService.refresh(originalRawToken);

        assertNotNull(firstResponse.refreshToken());

        assertThrows(
                InvalidRefreshTokenException.class,
                () -> refreshTokenService.refresh(originalRawToken)
        );

        assertEquals(
                2,
                countQuery(
                        "SELECT COUNT(*) FROM refresh_sessions WHERE family_id = ? AND revoked_at IS NOT NULL",
                        familyId
                ),
                "Replay must revoke both the consumed token and its replacement"
        );

        assertThrows(
                InvalidRefreshTokenException.class,
                () -> refreshTokenService.refresh(firstResponse.refreshToken())
        );
    }

    @Test
    void shouldLogoutOnlyTheSpecifiedTokenFamily() {
        UserAccount user = createUser();

        UUID firstFamilyId = UUID.randomUUID();
        UUID secondFamilyId = UUID.randomUUID();

        String firstRawToken = createSession(user, firstFamilyId);
        createSession(user, secondFamilyId);

        refreshTokenLogoutService.logout(firstRawToken);

        assertEquals(
                1,
                countQuery(
                        "SELECT COUNT(*) FROM refresh_sessions WHERE family_id = ? AND revoked_at IS NOT NULL",
                        firstFamilyId
                )
        );

        assertEquals(
                0,
                countQuery(
                        "SELECT COUNT(*) FROM refresh_sessions WHERE family_id = ? AND revoked_at IS NOT NULL",
                        secondFamilyId
                ),
                "Logging out one family must not revoke another login session"
        );
    }



    @Test
    void shouldNotMissReplacementSessionWhenLogoutRacesWithRefresh()
            throws Exception {

        UserAccount user = createUser();
        UUID familyId = UUID.randomUUID();

        String originalRawToken = createSession(user, familyId);

        RefreshTokenResponse firstResponse =
                refreshTokenService.refresh(originalRawToken);

        String currentRawToken = firstResponse.refreshToken();

        assertNotNull(currentRawToken);

        long advisoryLockKey = 739184620135L;

        ExecutorService executor = Executors.newFixedThreadPool(2);

        try (Connection lockConnection = dataSource.getConnection()) {

            try (PreparedStatement statement =
                         lockConnection.prepareStatement(
                                 "SELECT pg_advisory_lock(?)")) {
                statement.setLong(1, advisoryLockKey);
                statement.execute();
            }

            jdbcTemplate.execute("""
                    DROP TRIGGER IF EXISTS
                    pause_refresh_replacement_trigger
                    ON refresh_sessions
                    """);

            jdbcTemplate.execute("""
                    DROP FUNCTION IF EXISTS
                    pause_refresh_replacement()
                    """);

            jdbcTemplate.execute("""
                    CREATE FUNCTION pause_refresh_replacement()
                    RETURNS TRIGGER AS $$
                    BEGIN
                        PERFORM pg_advisory_xact_lock(739184620135);
                        RETURN NEW;
                    END;
                    $$ LANGUAGE plpgsql
                    """);

            jdbcTemplate.execute("""
                    CREATE TRIGGER pause_refresh_replacement_trigger
                    AFTER INSERT ON refresh_sessions
                    FOR EACH ROW
                    EXECUTE FUNCTION pause_refresh_replacement()
                    """);

            try {
                Future<RefreshTokenResponse> refreshFuture =
                        executor.submit(
                                () -> refreshTokenService.refresh(currentRawToken)
                        );

                awaitPostgresLockWait("advisory", false);

                Future<?> logoutFuture = executor.submit(
                        () -> refreshTokenLogoutService.logout(originalRawToken)
                );

                awaitPostgresLockWait("transactionid", false);

                try (PreparedStatement statement =
                             lockConnection.prepareStatement(
                                     "SELECT pg_advisory_unlock(?)")) {
                    statement.setLong(1, advisoryLockKey);
                    statement.execute();
                }

                RefreshTokenResponse replacementResponse =
                        refreshFuture.get(30, TimeUnit.SECONDS);

                assertNotNull(replacementResponse.refreshToken());

                logoutFuture.get(30, TimeUnit.SECONDS);

                assertEquals(
                        3,
                        countQuery(
                                "SELECT COUNT(*) FROM refresh_sessions WHERE family_id = ?",
                                familyId
                        ),
                        "The family should contain the original token and two replacements"
                );

                assertEquals(
                        0,
                        countQuery(
                                """
                                SELECT COUNT(*)
                                FROM refresh_sessions
                                WHERE family_id = ?
                                  AND revoked_at IS NULL
                                """,
                                familyId
                        ),
                        "Logout must revoke every session, including a replacement "
                                + "inserted while the family revocation was waiting"
                );

            } finally {
                try (PreparedStatement statement =
                             lockConnection.prepareStatement(
                                     "SELECT pg_advisory_unlock(?)")) {
                    statement.setLong(1, advisoryLockKey);
                    statement.execute();
                }
            }

        } finally {
            executor.shutdownNow();
            executor.awaitTermination(10, TimeUnit.SECONDS);

            jdbcTemplate.execute("""
                    DROP TRIGGER IF EXISTS
                    pause_refresh_replacement_trigger
                    ON refresh_sessions
                    """);

            jdbcTemplate.execute("""
                    DROP FUNCTION IF EXISTS
                    pause_refresh_replacement()
                    """);
        }
    }

    private void awaitPostgresLockWait(
            String waitEvent,
            boolean requireUpdateStatement
    ) throws InterruptedException {

        long deadline = System.nanoTime()
                + TimeUnit.SECONDS.toNanos(15);

        while (System.nanoTime() < deadline) {

            Boolean waiting = jdbcTemplate.queryForObject(
                    """
                    SELECT EXISTS (
                        SELECT 1
                        FROM pg_stat_activity
                        WHERE datname = current_database()
                          AND pid <> pg_backend_pid()
                          AND wait_event_type = 'Lock'
                          AND wait_event = ?
                          AND query ILIKE '%refresh_sessions%'
                          AND (
                              ? = FALSE
                              OR query ILIKE 'update%'
                          )
                    )
                    """,
                    Boolean.class,
                    waitEvent,
                    requireUpdateStatement
            );

            if (Boolean.TRUE.equals(waiting)) {
                return;
            }

            Thread.sleep(25);
        }

        throw new AssertionError(
                "Timed out waiting for PostgreSQL lock event: " + waitEvent
        );
    }

    @Test
    void shouldAllowOnlyOneConcurrentRefreshAndRevokeFamilyOnReplay()
            throws Exception {

        UserAccount user = createUser();
        UUID familyId = UUID.randomUUID();
        String originalRawToken = createSession(user, familyId);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<String> first = executor.submit(
                    () -> attemptConcurrentRefresh(originalRawToken, ready, start)
            );

            Future<String> second = executor.submit(
                    () -> attemptConcurrentRefresh(originalRawToken, ready, start)
            );

            assertTrue(
                    ready.await(10, TimeUnit.SECONDS),
                    "Both refresh requests should be ready before release"
            );

            start.countDown();

            String firstResult = first.get(30, TimeUnit.SECONDS);
            String secondResult = second.get(30, TimeUnit.SECONDS);

            assertEquals(
                    1,
                    java.util.stream.Stream.of(firstResult, secondResult)
                            .filter("SUCCESS"::equals)
                            .count(),
                    "Exactly one concurrent refresh request must succeed"
            );

            assertEquals(
                    1,
                    java.util.stream.Stream.of(firstResult, secondResult)
                            .filter("REJECTED"::equals)
                            .count(),
                    "The second request must be rejected as replay"
            );

            assertEquals(
                    2,
                    countQuery(
                            "SELECT COUNT(*) FROM refresh_sessions WHERE family_id = ? AND revoked_at IS NOT NULL",
                            familyId
                    ),
                    "Replay detection must revoke the entire token family"
            );
        } finally {
            executor.shutdownNow();
        }
    }

    private String attemptConcurrentRefresh(
            String rawToken,
            CountDownLatch ready,
            CountDownLatch start
    ) throws InterruptedException {

        ready.countDown();

        if (!start.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Concurrent test start timed out");
        }

        try {
            refreshTokenService.refresh(rawToken);
            return "SUCCESS";
        } catch (InvalidRefreshTokenException exception) {
            return "REJECTED";
        }
    }

    private UserAccount verifiedUser(
            String email,
            String displayName,
            String passwordHash
    ) {
        UserAccount user = new UserAccount(
                email,
                displayName,
                passwordHash
        );

        user.markEmailVerified();
        return user;
    }

    private void setUserStatus(UserAccount user, UserStatus status) {
        switch (status) {
            case PENDING_VERIFICATION -> {
                jdbcTemplate.update(
                        "UPDATE users SET status = ?, email_verified_at = NULL WHERE id = ?",
                        status.name(),
                        user.getId()
                );
                }
            case LOCKED -> user.lock();
            case DISABLED -> user.disable();
            case DELETED -> user.markDeleted();
            case ACTIVE -> throw new IllegalArgumentException(
                    "This helper is only for inactive statuses"
            );
        }

        if (status != UserStatus.PENDING_VERIFICATION) {
            userAccountRepository.saveAndFlush(user);
        }
    }

    private UserAccount createUser() {
        String uniqueEmail =
                "refresh-test-" + UUID.randomUUID() + "@example.com";

        return userAccountRepository.saveAndFlush(
                verifiedUser(
                        uniqueEmail,
                        "Refresh Integration Test",
                        "not-a-real-password-hash"
                )
        );
    }

    private String createSession(UserAccount user, UUID familyId) {
        String rawToken = refreshTokenGenerator.generateToken();

        RefreshSession session = new RefreshSession(
                user,
                familyId,
                refreshTokenGenerator.hashToken(rawToken),
                Instant.now().plusSeconds(30L * 24 * 60 * 60),
                null,
                "integration-test",
                "JUnit"
        );

        refreshSessionRepository.saveAndFlush(session);

        return rawToken;
    }

    private boolean booleanQuery(String sql, Object... args) {
        return Boolean.TRUE.equals(
                jdbcTemplate.queryForObject(sql, Boolean.class, args)
        );
    }

    private int countQuery(String sql, Object... args) {
        Integer count = jdbcTemplate.queryForObject(
                sql,
                Integer.class,
                args
        );

        return count == null ? 0 : count;
    }


    @Test
    void shouldIssueLoginAccessTokenWithValidAudience() {
        String email = "login-audience-" + UUID.randomUUID() + "@example.com";
        String rawPassword = "Integration-Test-Password-2026!";

        UserAccount user = userAccountRepository.saveAndFlush(
                verifiedUser(
                        email,
                        "Login Audience Integration Test",
                        passwordEncoder.encode(rawPassword)
                )
        );

        UserLoginResponse response = userLoginService.login(
                new UserLoginRequest(email, rawPassword)
        );

        Jwt decoded = jwtDecoder.decode(response.accessToken());

        assertEquals(user.getId().toString(), decoded.getSubject());
        assertEquals(
                JwtTokenConstants.ISSUER,
                decoded.getClaimAsString("iss")
        );
        assertTrue(
                decoded.getAudience().contains(JwtTokenConstants.AUDIENCE),
                "Login access token must contain the configured audience"
        );
        assertEquals(
                JwtTokenConstants.ACCESS_TOKEN_TYPE,
                decoded.getClaimAsString("token_type")
        );
    }

    @Test
    void shouldIssueRefreshAccessTokenWithValidAudience() {
        UserAccount user = createUser();
        UUID familyId = UUID.randomUUID();
        String originalRawToken = createSession(user, familyId);

        RefreshTokenResponse response =
                refreshTokenService.refresh(originalRawToken);

        Jwt decoded = jwtDecoder.decode(response.accessToken());

        assertEquals(user.getId().toString(), decoded.getSubject());
        assertEquals(
                JwtTokenConstants.ISSUER,
                decoded.getClaimAsString("iss")
        );
        assertTrue(
                decoded.getAudience().contains(JwtTokenConstants.AUDIENCE),
                "Refresh access token must contain the configured audience"
        );
        assertEquals(
                JwtTokenConstants.ACCESS_TOKEN_TYPE,
                decoded.getClaimAsString("token_type")
        );
    }


    @Test
    void shouldExposeActualPostgresEmailUniqueIndexViolation()
            throws Exception {

        String email =
                "registration-duplicate-" + UUID.randomUUID() + "@example.com";

        UserRegistrationRequest firstRequest =
                new UserRegistrationRequest(
                        email,
                        "Registration Integration Test",
                        "Integration-Test-Password-2026!",
                        "Registration Test Workspace One"
                );

        userRegistrationService.register(firstRequest);

        assertEquals(
                1,
                countQuery(
                        "SELECT COUNT(*) FROM users WHERE lower(email) = lower(?)",
                        email
                ),
                "The first registration must create exactly one user"
        );

        int workspaceCountBeforeDuplicate =
                countQuery("SELECT COUNT(*) FROM workspaces");

        UserRegistrationRequest duplicateRequest =
                new UserRegistrationRequest(
                        email,
                        "Duplicate Registration Test",
                        "Integration-Test-Password-2026!",
                        "Registration Test Workspace Two"
                );

        DataIntegrityViolationException exception = assertThrows(
                DataIntegrityViolationException.class,
                () -> userRegistrationService.register(duplicateRequest)
        );

        ConstraintViolationException constraintException = null;
        Throwable cause = exception;

        while (cause != null) {
            if (cause instanceof ConstraintViolationException violation) {
                constraintException = violation;
                break;
            }

            cause = cause.getCause();
        }

        assertNotNull(
                constraintException,
                "The real PostgreSQL violation must be exposed as a Hibernate constraint violation"
        );

        assertEquals(
                "uk_users_email_lower",
                constraintException.getConstraintName(),
                "Hibernate must expose the exact email unique-index name"
        );

        assertEquals(
                1,
                countQuery(
                        "SELECT COUNT(*) FROM users WHERE lower(email) = lower(?)",
                        email
                ),
                "Only one user may exist for the email"
        );

        assertEquals(
                workspaceCountBeforeDuplicate,
                countQuery("SELECT COUNT(*) FROM workspaces"),
                "The duplicate registration transaction must roll back its workspace"
        );
    }


    @Test
    void shouldAllowOnlyOneConcurrentRegistrationForSameEmail()
            throws Exception {

        String email =
                "registration-concurrent-" + UUID.randomUUID() + "@example.com";

        UserRegistrationRequest firstRequest =
                new UserRegistrationRequest(
                        email,
                        "Concurrent Registration One",
                        "Integration-Test-Password-2026!",
                        "Concurrent Workspace One"
                );

        UserRegistrationRequest secondRequest =
                new UserRegistrationRequest(
                        email,
                        "Concurrent Registration Two",
                        "Integration-Test-Password-2026!",
                        "Concurrent Workspace Two"
                );

        int workspaceCountBefore =
                countQuery("SELECT COUNT(*) FROM workspaces");

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<String> first = executor.submit(
                    () -> attemptConcurrentRegistration(
                            firstRequest, ready, start
                    )
            );

            Future<String> second = executor.submit(
                    () -> attemptConcurrentRegistration(
                            secondRequest, ready, start
                    )
            );

            assertTrue(
                    ready.await(10, TimeUnit.SECONDS),
                    "Both registration requests must be ready before release"
            );

            start.countDown();

            String firstResult = first.get(30, TimeUnit.SECONDS);
            String secondResult = second.get(30, TimeUnit.SECONDS);

            assertEquals(
                    1,
                    java.util.stream.Stream.of(firstResult, secondResult)
                            .filter("SUCCESS"::equals)
                            .count(),
                    "Exactly one concurrent registration must succeed"
            );

            assertEquals(
                    1,
                    java.util.stream.Stream.of(firstResult, secondResult)
                            .filter("DUPLICATE:uk_users_email_lower"::equals)
                            .count(),
                    "The losing registration must expose the email unique-index violation"
            );

            assertEquals(
                    1,
                    countQuery(
                            "SELECT COUNT(*) FROM users WHERE lower(email) = lower(?)",
                            email
                    ),
                    "Only one user may be created for the email"
            );

            assertEquals(
                    workspaceCountBefore + 1,
                    countQuery("SELECT COUNT(*) FROM workspaces"),
                    "The losing registration must roll back its workspace"
            );
        } finally {
            executor.shutdownNow();
        }
    }


    @Test
    void shouldAtomicallyCreateRegistrationVerificationTokenAndEncryptedOutbox() {
        String email =
                "registration-outbox-" + UUID.randomUUID() + "@example.com";
        String workspaceName =
                "Registration Outbox Workspace " + UUID.randomUUID();

        userRegistrationService.register(
                new UserRegistrationRequest(
                        email,
                        "Registration Outbox Integration Test",
                        "Integration-Test-Password-2026!",
                        workspaceName
                )
        );

        UUID userId = jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE email = ?",
                UUID.class,
                email
        );

        assertNotNull(userId);

        Map<String, Object> registeredUser = jdbcTemplate.queryForMap(
                "SELECT status, email_verified_at FROM users WHERE id = ?",
                userId
        );

        assertEquals(
                "PENDING_VERIFICATION",
                registeredUser.get("status"),
                "Newly registered users must remain pending verification"
        );

        assertEquals(
                null,
                registeredUser.get("email_verified_at"),
                "Newly registered users must not have a verification timestamp"
        );

        assertEquals(
                1,
                countQuery(
                        "SELECT COUNT(*) FROM workspaces WHERE name = ?",
                        workspaceName
                )
        );

        assertEquals(
                1,
                countQuery(
                        "SELECT COUNT(*) FROM workspace_memberships WHERE user_id = ?",
                        userId
                )
        );

        assertEquals(
                1,
                countQuery(
                        "SELECT COUNT(*) FROM email_verification_tokens WHERE user_id = ?",
                        userId
                )
        );

        assertEquals(
                1,
                countQuery(
                        "SELECT COUNT(*) FROM email_outbox WHERE aggregate_id = ?",
                        userId
                )
        );

        Map<String, Object> outbox = jdbcTemplate.queryForMap(
                """
                SELECT id, event_type, aggregate_id, recipient_email,
                       payload_ciphertext, payload_nonce,
                       encryption_key_version, status
                FROM email_outbox
                WHERE aggregate_id = ?
                """,
                userId
        );

        UUID outboxId = (UUID) outbox.get("id");
        assertNotNull(outboxId);

        assertEquals("EMAIL_VERIFICATION_REQUESTED", outbox.get("event_type"));
        assertEquals(userId, outbox.get("aggregate_id"));
        assertEquals(email, outbox.get("recipient_email"));
        assertEquals("PENDING", outbox.get("status"));

        byte[] ciphertext = (byte[]) outbox.get("payload_ciphertext");
        byte[] nonce = (byte[]) outbox.get("payload_nonce");
        String keyVersion = (String) outbox.get("encryption_key_version");

        assertNotNull(ciphertext);
        assertNotNull(nonce);
        assertEquals(12, nonce.length);

        byte[] plaintext = emailOutboxPayloadEncryptor.decrypt(
                outboxId,
                userId,
                ciphertext,
                nonce,
                keyVersion
        );

        Map<?, ?> payload = jsonMapper.readValue(plaintext, Map.class);

        assertEquals(1, ((Number) payload.get("schemaVersion")).intValue());
        assertEquals(userId.toString(), payload.get("userId"));

        String rawToken = (String) payload.get("verificationToken");
        assertNotNull(rawToken);
        assertFalse(rawToken.isBlank());

        String tokenHash =
                emailVerificationTokenGenerator.hashToken(rawToken);

        assertEquals(
                1,
                countQuery(
                        """
                        SELECT COUNT(*)
                        FROM email_verification_tokens
                        WHERE user_id = ? AND token_hash = ?
                        """,
                        userId,
                        tokenHash
                )
        );

        assertEquals(
                0,
                countQuery(
                        """
                        SELECT COUNT(*)
                        FROM email_verification_tokens
                        WHERE user_id = ? AND token_hash = ?
                        """,
                        userId,
                        rawToken
                ),
                "Raw verification token must never be persisted as token_hash"
        );
    }

    @Test
    void shouldRollbackEntireRegistrationWhenVerificationTokenInsertFails() {
        String email =
                "registration-token-failure-" + UUID.randomUUID() + "@example.com";
        String workspaceName =
                "Registration Token Failure Workspace " + UUID.randomUUID();

        jdbcTemplate.execute("""
                CREATE OR REPLACE FUNCTION fail_registration_verification_token_insert()
                RETURNS TRIGGER AS $$
                BEGIN
                    RAISE EXCEPTION 'Simulated registration token insert failure'
                        USING ERRCODE = 'P0001';
                END;
                $$ LANGUAGE plpgsql
                """);

        jdbcTemplate.execute("""
                CREATE TRIGGER fail_registration_verification_token_insert_trigger
                BEFORE INSERT ON email_verification_tokens
                FOR EACH ROW
                EXECUTE FUNCTION fail_registration_verification_token_insert()
                """);

        try {
            assertThrows(
                    RuntimeException.class,
                    () -> userRegistrationService.register(
                            new UserRegistrationRequest(
                                    email,
                                    "Registration Token Failure Test",
                                    "Integration-Test-Password-2026!",
                                    workspaceName
                            )
                    )
            );
        } finally {
            jdbcTemplate.execute("""
                    DROP TRIGGER IF EXISTS
                    fail_registration_verification_token_insert_trigger
                    ON email_verification_tokens
                    """);

            jdbcTemplate.execute("""
                    DROP FUNCTION IF EXISTS
                    fail_registration_verification_token_insert()
                    """);
        }

        assertRegistrationCompletelyRolledBack(email, workspaceName);
    }

    @Test
    void shouldRollbackEntireRegistrationWhenOutboxInsertFails() {
        String email =
                "registration-outbox-failure-" + UUID.randomUUID() + "@example.com";
        String workspaceName =
                "Registration Outbox Failure Workspace " + UUID.randomUUID();

        jdbcTemplate.execute("""
                CREATE OR REPLACE FUNCTION fail_registration_email_outbox_insert()
                RETURNS TRIGGER AS $$
                BEGIN
                    RAISE EXCEPTION 'Simulated registration outbox insert failure'
                        USING ERRCODE = 'P0001';
                END;
                $$ LANGUAGE plpgsql
                """);

        jdbcTemplate.execute("""
                CREATE TRIGGER fail_registration_email_outbox_insert_trigger
                BEFORE INSERT ON email_outbox
                FOR EACH ROW
                EXECUTE FUNCTION fail_registration_email_outbox_insert()
                """);

        try {
            assertThrows(
                    RuntimeException.class,
                    () -> userRegistrationService.register(
                            new UserRegistrationRequest(
                                    email,
                                    "Registration Outbox Failure Test",
                                    "Integration-Test-Password-2026!",
                                    workspaceName
                            )
                    )
            );
        } finally {
            jdbcTemplate.execute("""
                    DROP TRIGGER IF EXISTS
                    fail_registration_email_outbox_insert_trigger
                    ON email_outbox
                    """);

            jdbcTemplate.execute("""
                    DROP FUNCTION IF EXISTS
                    fail_registration_email_outbox_insert()
                    """);
        }

        assertRegistrationCompletelyRolledBack(email, workspaceName);
    }

    @Test
    void shouldRollbackEntireRegistrationWhenOutboxEncryptionFails() {
        String email =
                "registration-encryption-failure-" + UUID.randomUUID()
                        + "@example.com";
        String workspaceName =
                "Registration Encryption Failure Workspace " + UUID.randomUUID();

        doThrow(new IllegalStateException(
                "Simulated email outbox encryption failure"
        )).when(emailOutboxPayloadEncryptor).encrypt(
                any(UUID.class),
                any(UUID.class),
                any(byte[].class)
        );

        assertThrows(
                IllegalStateException.class,
                () -> userRegistrationService.register(
                        new UserRegistrationRequest(
                                email,
                                "Registration Encryption Failure Test",
                                "Integration-Test-Password-2026!",
                                workspaceName
                        )
                )
        );

        assertRegistrationCompletelyRolledBack(email, workspaceName);
    }

    private void assertRegistrationCompletelyRolledBack(
            String email,
            String workspaceName
    ) {
        assertEquals(
                0,
                countQuery(
                        "SELECT COUNT(*) FROM users WHERE email = ?",
                        email
                ),
                "Failed registration must not leave a user"
        );

        assertEquals(
                0,
                countQuery(
                        "SELECT COUNT(*) FROM workspaces WHERE name = ?",
                        workspaceName
                ),
                "Failed registration must not leave a workspace"
        );

        assertEquals(
                0,
                countQuery(
                        """
                        SELECT COUNT(*)
                        FROM workspace_memberships wm
                        JOIN users u ON u.id = wm.user_id
                        WHERE u.email = ?
                        """,
                        email
                ),
                "Failed registration must not leave a membership"
        );

        assertEquals(
                0,
                countQuery(
                        """
                        SELECT COUNT(*)
                        FROM email_verification_tokens evt
                        JOIN users u ON u.id = evt.user_id
                        WHERE u.email = ?
                        """,
                        email
                ),
                "Failed registration must not leave a verification token"
        );

        assertEquals(
                0,
                countQuery(
                        "SELECT COUNT(*) FROM email_outbox WHERE recipient_email = ?",
                        email
                ),
                "Failed registration must not leave an outbox message"
        );
    }

    private String attemptConcurrentRegistration(
            UserRegistrationRequest request,
            CountDownLatch ready,
            CountDownLatch start
    ) throws InterruptedException {

        ready.countDown();

        if (!start.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException(
                    "Concurrent registration test start timed out"
            );
        }

        try {
            userRegistrationService.register(request);
            return "SUCCESS";
        } catch (DataIntegrityViolationException exception) {
            Throwable cause = exception;

            while (cause != null) {
                if (cause instanceof ConstraintViolationException violation) {
                    return "DUPLICATE:" + violation.getConstraintName();
                }

                cause = cause.getCause();
            }

            throw exception;
        }
    }

}
