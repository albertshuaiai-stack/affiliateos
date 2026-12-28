package com.affiliateos.backend.membership.application;

import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.domain.WorkspaceMemberInvitation;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMemberInvitationRepository;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.membership.web.WorkspaceMemberInvitationCreatedResponse;
import com.affiliateos.backend.platform.exception.ApiExceptionHandler;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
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
class WorkspaceMemberInvitationServicePostgresIntegrationTests {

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
    private WorkspaceMemberInvitationService invitationService;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private WorkspaceMembershipRepository membershipRepository;

    @Autowired
    private WorkspaceMemberInvitationRepository invitationRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private InvitationTokenGenerator tokenGenerator;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void shouldReplaceExpiredPendingInvitationWithoutViolatingPartialUniqueIndex() {
        TestFixture fixture = createFixture();
        UUID oldInvitationId = insertExpiredPendingInvitation(fixture);

        WorkspaceMemberInvitationCreatedResponse response =
                invitationService.createInvitation(
                        fixture.workspace().getId(),
                        fixture.invitedUser().getEmail(),
                        fixture.inviter().getId()
                );

        assertNotNull(response.token());
        assertNotNull(response.expiresAt());

        UUID newInvitationId = jdbcTemplate.queryForObject(
                """
                SELECT id
                FROM workspace_member_invitations
                WHERE workspace_id = ?
                  AND invited_user_id = ?
                  AND status = 'PENDING'
                """,
                UUID.class,
                fixture.workspace().getId(),
                fixture.invitedUser().getId()
        );

        assertNotNull(newInvitationId);
        assertNotEquals(oldInvitationId, newInvitationId);

        assertEquals("REVOKED", invitationStatus(oldInvitationId));
        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM workspace_member_invitations
                WHERE id = ?
                  AND revoked_at IS NOT NULL
                  AND accepted_at IS NULL
                """,
                oldInvitationId
        ));

        assertEquals("PENDING", invitationStatus(newInvitationId));
        assertEquals(tokenGenerator.hashToken(response.token()), stringQuery(
                "SELECT token_hash FROM workspace_member_invitations WHERE id = ?",
                newInvitationId
        ));

        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM workspace_member_invitations
                WHERE workspace_id = ?
                  AND invited_user_id = ?
                  AND status = 'PENDING'
                """,
                fixture.workspace().getId(),
                fixture.invitedUser().getId()
        ));
        assertEquals(2, count(
                """
                SELECT COUNT(*)
                FROM workspace_member_invitations
                WHERE workspace_id = ?
                  AND invited_user_id = ?
                """,
                fixture.workspace().getId(),
                fixture.invitedUser().getId()
        ));

        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM audit_logs
                WHERE workspace_id = ?
                  AND action = 'WORKSPACE_MEMBER_INVITED'
                  AND resource_type = 'WORKSPACE_MEMBER_INVITATION'
                  AND resource_id = ?
                  AND metadata ->> 'invitedUserId' = ?
                """,
                fixture.workspace().getId(),
                newInvitationId.toString(),
                fixture.invitedUser().getId().toString()
        ));

        assertEquals("INVITED", stringQuery(
                """
                SELECT status
                FROM workspace_memberships
                WHERE workspace_id = ?
                  AND user_id = ?
                """,
                fixture.workspace().getId(),
                fixture.invitedUser().getId()
        ));
        assertEquals(0, count(
                """
                SELECT COUNT(*)
                FROM membership_roles mr
                JOIN workspace_memberships m ON m.id = mr.membership_id
                WHERE m.workspace_id = ?
                  AND m.user_id = ?
                """,
                fixture.workspace().getId(),
                fixture.invitedUser().getId()
        ));
    }

    @Test
    void shouldRollbackRevocationWhenReplacementInvitationInsertFails() {
        TestFixture fixture = createFixture();
        UUID oldInvitationId = insertExpiredPendingInvitation(fixture);

        jdbcTemplate.execute("DROP TRIGGER IF EXISTS fail_workspace_member_invitation_insert_trigger ON workspace_member_invitations");
        jdbcTemplate.execute("DROP FUNCTION IF EXISTS fail_workspace_member_invitation_insert()");
        jdbcTemplate.execute("""
                CREATE OR REPLACE FUNCTION fail_workspace_member_invitation_insert()
                RETURNS TRIGGER AS $$
                BEGIN
                    RAISE EXCEPTION 'Simulated workspace member invitation insert failure'
                        USING ERRCODE = 'P0001';
                END;
                $$ LANGUAGE plpgsql
                """);
        jdbcTemplate.execute("""
                CREATE TRIGGER fail_workspace_member_invitation_insert_trigger
                BEFORE INSERT ON workspace_member_invitations
                FOR EACH ROW
                EXECUTE FUNCTION fail_workspace_member_invitation_insert()
                """);

        try {
            assertThrows(RuntimeException.class, () ->
                    invitationService.createInvitation(
                            fixture.workspace().getId(),
                            fixture.invitedUser().getEmail(),
                            fixture.inviter().getId()
                    )
            );
        } finally {
            jdbcTemplate.execute("DROP TRIGGER IF EXISTS fail_workspace_member_invitation_insert_trigger ON workspace_member_invitations");
            jdbcTemplate.execute("DROP FUNCTION IF EXISTS fail_workspace_member_invitation_insert()");
        }

        assertEquals("PENDING", invitationStatus(oldInvitationId));
        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM workspace_member_invitations
                WHERE id = ?
                  AND status = 'PENDING'
                  AND revoked_at IS NULL
                """,
                oldInvitationId
        ));
        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM workspace_member_invitations
                WHERE workspace_id = ?
                  AND invited_user_id = ?
                """,
                fixture.workspace().getId(),
                fixture.invitedUser().getId()
        ));
        assertEquals(0, count(
                """
                SELECT COUNT(*)
                FROM audit_logs
                WHERE workspace_id = ?
                  AND action = 'WORKSPACE_MEMBER_INVITED'
                """,
                fixture.workspace().getId()
        ));
    }

    @Test
    void shouldAllowOnlyOneConcurrentInitialInvitationCreation() throws Exception {
        TestFixture fixture = createFixture();

        int workerCount = 2;
        CountDownLatch ready = new CountDownLatch(workerCount);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(workerCount);

        try {
            List<Future<Boolean>> futures = new ArrayList<>();

            for (int i = 0; i < workerCount; i++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();

                    if (!start.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException(
                                "Timed out waiting for concurrent start"
                        );
                    }

                    try {
                        invitationService.createInvitation(
                                fixture.workspace().getId(),
                                fixture.invitedUser().getEmail(),
                                fixture.inviter().getId()
                        );
                        return true;
                    } catch (WorkspaceMemberInvitationAlreadyPendingException exception) {
                        return false;
                    }
                }));
            }

            assertTrue(ready.await(10, TimeUnit.SECONDS));

            start.countDown();

            int successCount = 0;
            for (Future<Boolean> future : futures) {
                if (future.get(30, TimeUnit.SECONDS)) {
                    successCount++;
                }
            }

            assertEquals(
                    1,
                    successCount,
                    "Exactly one concurrent creation may succeed"
            );
        } finally {
            start.countDown();
            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(10, TimeUnit.SECONDS),
                    "Concurrent creation workers must terminate"
            );
        }

        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM workspace_member_invitations
                WHERE workspace_id = ?
                  AND invited_user_id = ?
                """,
                fixture.workspace().getId(),
                fixture.invitedUser().getId()
        ));
        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM workspace_member_invitations
                WHERE workspace_id = ?
                  AND invited_user_id = ?
                  AND status = 'PENDING'
                """,
                fixture.workspace().getId(),
                fixture.invitedUser().getId()
        ));
        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM audit_logs
                WHERE workspace_id = ?
                  AND action = 'WORKSPACE_MEMBER_INVITED'
                """,
                fixture.workspace().getId()
        ));
        assertEquals("INVITED", stringQuery(
                """
                SELECT status
                FROM workspace_memberships
                WHERE workspace_id = ? AND user_id = ?
                """,
                fixture.workspace().getId(),
                fixture.invitedUser().getId()
        ));
    }

    @Test
    void shouldRecognizeRealPendingPartialUniqueIndexConflict() {
        TestFixture fixture = createFixture();
        insertExpiredPendingInvitation(fixture);

        WorkspaceMemberInvitation duplicate = new WorkspaceMemberInvitation(
                fixture.workspace(),
                fixture.invitedUser(),
                fixture.inviter(),
                tokenGenerator.hashToken("duplicate-" + UUID.randomUUID()),
                Instant.now().minus(Duration.ofHours(1)),
                Instant.now().plus(Duration.ofDays(1))
        );

        DataIntegrityViolationException exception = assertThrows(
                DataIntegrityViolationException.class,
                () -> invitationRepository.saveAndFlush(duplicate)
        );

        ResponseEntity<?> response =
                new ApiExceptionHandler().handleDataConflict(exception);

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals(
                "INVITATION_ALREADY_PENDING",
                ((ProblemDetail) response.getBody())
                        .getProperties()
                        .get("code")
        );
    }

    private TestFixture createFixture() {
        Workspace workspace = workspaceRepository.saveAndFlush(
                new Workspace(
                        "Invitation PG Test",
                        "invitation-pg-" + UUID.randomUUID()
                )
        );
        UserAccount inviter = createActiveUser("invitation-owner");
        UserAccount invitedUser = createActiveUser("invitation-invited");

        Role ownerRole = roleRepository.findByCode("OWNER").orElseThrow();
        WorkspaceMembership ownerMembership =
                new WorkspaceMembership(workspace, inviter);
        ownerMembership.assignRole(ownerRole);
        membershipRepository.saveAndFlush(ownerMembership);

        membershipRepository.saveAndFlush(
                WorkspaceMembership.invited(workspace, invitedUser)
        );

        return new TestFixture(workspace, inviter, invitedUser);
    }

    private UUID insertExpiredPendingInvitation(TestFixture fixture) {
        WorkspaceMemberInvitation invitation = new WorkspaceMemberInvitation(
                fixture.workspace(),
                fixture.invitedUser(),
                fixture.inviter(),
                tokenGenerator.hashToken("expired-" + UUID.randomUUID()),
                Instant.now().minus(Duration.ofDays(8)),
                Instant.now().minus(Duration.ofDays(1))
        );

        return invitationRepository.saveAndFlush(invitation).getId();
    }

    private UserAccount createActiveUser(String prefix) {
        UserAccount user = new UserAccount(
                prefix + "-" + UUID.randomUUID() + "@example.test",
                "Invitation " + prefix,
                passwordEncoder.encode("Test-Password-123!")
        );
        user.markEmailVerified();

        return userAccountRepository.saveAndFlush(user);
    }

    private String invitationStatus(UUID invitationId) {
        return stringQuery(
                "SELECT status FROM workspace_member_invitations WHERE id = ?",
                invitationId
        );
    }

    private String stringQuery(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, String.class, args);
    }

    private int count(String sql, Object... args) {
        Integer result = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return result == null ? 0 : result;
    }

    private record TestFixture(
            Workspace workspace,
            UserAccount inviter,
            UserAccount invitedUser
    ) {
    }
}
