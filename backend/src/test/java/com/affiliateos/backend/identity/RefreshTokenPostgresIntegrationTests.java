package com.affiliateos.backend.identity;

import com.affiliateos.backend.identity.application.InvalidRefreshTokenException;
import com.affiliateos.backend.identity.application.RefreshTokenGenerator;
import com.affiliateos.backend.identity.application.RefreshTokenLogoutService;
import com.affiliateos.backend.identity.application.RefreshTokenService;
import com.affiliateos.backend.identity.domain.RefreshSession;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.RefreshSessionRepository;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.identity.web.RefreshTokenResponse;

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
import java.util.UUID;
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

@SpringBootTest
@Testcontainers
class RefreshTokenPostgresIntegrationTests {

    @Container
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:16-alpine")
                    .withDatabaseName("affiliateos_test")
                    .withUsername("affiliateos_test")
                    .withPassword("affiliateos_test");

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private RefreshSessionRepository refreshSessionRepository;

    @Autowired
    private RefreshTokenGenerator refreshTokenGenerator;

    @Autowired
    private RefreshTokenService refreshTokenService;

    @Autowired
    private RefreshTokenLogoutService refreshTokenLogoutService;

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

    private UserAccount createUser() {
        String uniqueEmail =
                "refresh-test-" + UUID.randomUUID() + "@example.com";

        return userAccountRepository.saveAndFlush(
                new UserAccount(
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
}
