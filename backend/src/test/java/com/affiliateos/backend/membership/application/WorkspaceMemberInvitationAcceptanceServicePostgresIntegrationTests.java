package com.affiliateos.backend.membership.application;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.application.InvalidWorkspaceMemberInvitationException.Reason;
import com.affiliateos.backend.membership.application.WorkspaceInvitationInvariantException.InvariantReason;
import com.affiliateos.backend.membership.domain.WorkspaceMemberInvitation;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMemberInvitationRepository;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.membership.web.WorkspaceMembershipResponse;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Testcontainers
class WorkspaceMemberInvitationAcceptanceServicePostgresIntegrationTests {

    private static final String ACCEPTED_ACTION =
            "WORKSPACE_MEMBER_INVITATION_ACCEPTED";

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
    private WorkspaceMemberInvitationAcceptanceService acceptanceService;

    @Autowired
    private WorkspaceMemberInvitationService invitationService;

    @Autowired
    private PlatformTransactionManager transactionManager;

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
    void shouldAcceptInvitationAndPersistActiveMembershipWithOnlyMemberRole() {
        Fixture fixture = createFixture();

        WorkspaceMembershipResponse response = acceptanceService.acceptInvitation(
                fixture.workspace().getId(),
                fixture.invitedUser().getId(),
                fixture.rawToken()
        );

        assertEquals("ACTIVE", response.status());
        assertEquals(fixture.invitedUser().getId(), response.userId());
        assertEquals(1, response.roles().size());
        assertEquals("MEMBER", response.roles().getFirst().code());
        assertEquals("ACTIVE", invitationTargetResponseStatus(fixture));

        assertEquals("ACCEPTED", invitationStatus(fixture.invitationId()));
        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM workspace_member_invitations
                WHERE id = ?
                  AND accepted_at IS NOT NULL
                  AND revoked_at IS NULL
                """,
                fixture.invitationId()
        ));
        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM workspace_member_invitations i
                JOIN workspace_memberships m
                  ON m.workspace_id = i.workspace_id
                 AND m.user_id = i.invited_user_id
                WHERE i.id = ?
                  AND i.accepted_at = m.joined_at
                  AND m.status = 'ACTIVE'
                """,
                fixture.invitationId()
        ));
        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM membership_roles mr
                JOIN roles r ON r.id = mr.role_id
                WHERE mr.membership_id = ?
                  AND r.code = 'MEMBER'
                """,
                fixture.membershipId()
        ));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM membership_roles WHERE membership_id = ?",
                fixture.membershipId()
        ));
        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM audit_logs
                WHERE workspace_id = ?
                  AND action = ?
                  AND resource_type = 'WORKSPACE_MEMBER_INVITATION'
                  AND resource_id = ?
                  AND metadata ->> 'invitedUserId' = ?
                  AND (SELECT COUNT(*) FROM jsonb_object_keys(metadata)) = 1
                """,
                fixture.workspace().getId(),
                ACCEPTED_ACTION,
                fixture.invitationId().toString(),
                fixture.invitedUser().getId().toString()
        ));
        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM workspace_member_invitations
                WHERE id = ? AND token_hash = ?
                """,
                fixture.invitationId(),
                tokenGenerator.hashToken(fixture.rawToken())
        ));
        assertEquals(0, count(
                "SELECT COUNT(*) FROM workspace_member_invitations WHERE token_hash = ?",
                fixture.rawToken()
        ));
    }

    @Test
    void shouldAllowOnlyOneConcurrentAcceptanceOfSameToken() throws Exception {
        Fixture fixture = createFixture();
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
                        acceptanceService.acceptInvitation(
                                fixture.workspace().getId(),
                                fixture.invitedUser().getId(),
                                fixture.rawToken()
                        );
                        return true;
                    } catch (InvalidWorkspaceMemberInvitationException exception) {
                        assertTrue(
                                exception.getReason() == Reason.ALREADY_ACCEPTED
                                        || exception.getReason()
                                        == Reason.MEMBERSHIP_NOT_INVITED,
                                "Unexpected loser reason: " + exception.getReason()
                        );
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
                    "Exactly one concurrent acceptance may succeed"
            );
        } finally {
            start.countDown();
            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(10, TimeUnit.SECONDS),
                    "Concurrent acceptance workers must terminate"
            );
        }

        assertEquals("ACCEPTED", invitationStatus(fixture.invitationId()));
        assertEquals("ACTIVE", stringQuery(
                "SELECT status FROM workspace_memberships WHERE id = ?",
                fixture.membershipId()
        ));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM membership_roles WHERE membership_id = ?",
                fixture.membershipId()
        ));
        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM audit_logs
                WHERE workspace_id = ?
                  AND action = ?
                """,
                fixture.workspace().getId(),
                ACCEPTED_ACTION
        ));
    }

    @Test
    void shouldRollbackAcceptanceWhenAuditInsertFails() {
        Fixture fixture = createFixture();

        jdbcTemplate.execute("DROP TRIGGER IF EXISTS fail_invitation_acceptance_audit_trigger ON audit_logs");
        jdbcTemplate.execute("DROP FUNCTION IF EXISTS fail_invitation_acceptance_audit()");
        jdbcTemplate.execute("""
                CREATE OR REPLACE FUNCTION fail_invitation_acceptance_audit()
                RETURNS TRIGGER AS $$
                BEGIN
                    RAISE EXCEPTION 'Simulated audit insert failure'
                        USING ERRCODE = 'P0001';
                END;
                $$ LANGUAGE plpgsql
                """);
        jdbcTemplate.execute("""
                CREATE TRIGGER fail_invitation_acceptance_audit_trigger
                BEFORE INSERT ON audit_logs
                FOR EACH ROW
                EXECUTE FUNCTION fail_invitation_acceptance_audit()
                """);

        try {
            assertThrows(RuntimeException.class, () ->
                    acceptanceService.acceptInvitation(
                            fixture.workspace().getId(),
                            fixture.invitedUser().getId(),
                            fixture.rawToken()
                    )
            );
        } finally {
            jdbcTemplate.execute("DROP TRIGGER IF EXISTS fail_invitation_acceptance_audit_trigger ON audit_logs");
            jdbcTemplate.execute("DROP FUNCTION IF EXISTS fail_invitation_acceptance_audit()");
        }

        assertNoAcceptanceSideEffects(fixture);
        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM workspace_memberships
                WHERE id = ?
                  AND status = 'INVITED'
                  AND joined_at IS NULL
                """,
                fixture.membershipId()
        ));
    }

    @Test
    void shouldRejectExpiredInvitationWithoutSideEffects() {
        Fixture fixture = createFixture();
        jdbcTemplate.update(
                """
                UPDATE workspace_member_invitations
                SET created_at = CURRENT_TIMESTAMP - INTERVAL '8 days',
                    expires_at = CURRENT_TIMESTAMP - INTERVAL '1 day'
                WHERE id = ?
                """,
                fixture.invitationId()
        );

        assertRejected(Reason.EXPIRED, fixture);
        assertNoAcceptanceSideEffects(fixture);
    }

    @Test
    void shouldRejectRevokedInvitationWithoutSideEffects() {
        Fixture fixture = createFixture();
        jdbcTemplate.update(
                """
                UPDATE workspace_member_invitations
                SET status = 'REVOKED', revoked_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """,
                fixture.invitationId()
        );

        assertRejected(Reason.REVOKED, fixture);

        assertEquals("REVOKED", invitationStatus(fixture.invitationId()));
        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM workspace_member_invitations
                WHERE id = ?
                  AND revoked_at IS NOT NULL
                  AND accepted_at IS NULL
                """,
                fixture.invitationId()
        ));
        assertEquals("INVITED", stringQuery(
                "SELECT status FROM workspace_memberships WHERE id = ?",
                fixture.membershipId()
        ));
        assertEquals(0, count(
                "SELECT COUNT(*) FROM membership_roles WHERE membership_id = ?",
                fixture.membershipId()
        ));
        assertEquals(0, count(
                """
                SELECT COUNT(*)
                FROM audit_logs
                WHERE workspace_id = ? AND action = ?
                """,
                fixture.workspace().getId(),
                ACCEPTED_ACTION
        ));
    }

    @Test
    void shouldRejectAlreadyAcceptedInvitationWithoutDuplicateAudit() {
        Fixture fixture = createFixture();
        acceptanceService.acceptInvitation(
                fixture.workspace().getId(),
                fixture.invitedUser().getId(),
                fixture.rawToken()
        );

        assertRejected(Reason.ALREADY_ACCEPTED, fixture);

        assertEquals("ACCEPTED", invitationStatus(fixture.invitationId()));
        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM audit_logs
                WHERE workspace_id = ? AND action = ?
                """,
                fixture.workspace().getId(),
                ACCEPTED_ACTION
        ));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM membership_roles WHERE membership_id = ?",
                fixture.membershipId()
        ));
    }

    @Test
    void shouldRejectWrongUserWithoutSideEffects() {
        Fixture fixture = createFixture();
        UserAccount otherUser = createActiveUser("acceptance-other");

        InvalidWorkspaceMemberInvitationException exception = assertThrows(
                InvalidWorkspaceMemberInvitationException.class,
                () -> acceptanceService.acceptInvitation(
                        fixture.workspace().getId(),
                        otherUser.getId(),
                        fixture.rawToken()
                )
        );

        assertEquals(Reason.WRONG_USER, exception.getReason());
        assertNoAcceptanceSideEffects(fixture);
    }

    @Test
    void shouldRejectWrongWorkspaceWithoutSideEffects() {
        Fixture fixture = createFixture();
        Workspace otherWorkspace = workspaceRepository.saveAndFlush(
                new Workspace("Acceptance PG Other", "acceptance-pg-other-" + UUID.randomUUID())
        );

        InvalidWorkspaceMemberInvitationException exception = assertThrows(
                InvalidWorkspaceMemberInvitationException.class,
                () -> acceptanceService.acceptInvitation(
                        otherWorkspace.getId(),
                        fixture.invitedUser().getId(),
                        fixture.rawToken()
                )
        );

        assertEquals(Reason.WRONG_WORKSPACE, exception.getReason());
        assertNoAcceptanceSideEffects(fixture);
    }

    @Test
    void shouldRejectInactiveWorkspaceWithoutSideEffects() {
        Fixture fixture = createFixture();
        jdbcTemplate.update(
                "UPDATE workspaces SET status = 'SUSPENDED' WHERE id = ?",
                fixture.workspace().getId()
        );

        assertRejected(Reason.WORKSPACE_UNAVAILABLE, fixture);
        assertNoAcceptanceSideEffects(fixture);
    }

    @Test
    void shouldRejectInactiveInvitedUserWithoutSideEffects() {
        Fixture fixture = createFixture();
        jdbcTemplate.update(
                "UPDATE users SET status = 'DISABLED' WHERE id = ?",
                fixture.invitedUser().getId()
        );

        assertRejected(Reason.USER_UNAVAILABLE, fixture);
        assertNoAcceptanceSideEffects(fixture);
    }

    @Test
    void shouldRejectMembershipThatIsNotInvitedWithoutSideEffects() {
        Fixture fixture = createFixture();
        jdbcTemplate.update(
                """
                UPDATE workspace_memberships
                SET status = 'SUSPENDED', joined_at = CURRENT_TIMESTAMP
                WHERE id = ?
                """,
                fixture.membershipId()
        );

        assertRejected(Reason.MEMBERSHIP_NOT_INVITED, fixture);

        assertEquals("PENDING", invitationStatus(fixture.invitationId()));
        assertEquals("SUSPENDED", stringQuery(
                "SELECT status FROM workspace_memberships WHERE id = ?",
                fixture.membershipId()
        ));
        assertEquals(0, count(
                "SELECT COUNT(*) FROM membership_roles WHERE membership_id = ?",
                fixture.membershipId()
        ));
        assertEquals(0, count(
                """
                SELECT COUNT(*)
                FROM audit_logs
                WHERE workspace_id = ? AND action = ?
                """,
                fixture.workspace().getId(),
                ACCEPTED_ACTION
        ));
    }

    @Test
    void shouldRejectInvitedMembershipThatAlreadyHasRoles() {
        Fixture fixture = createFixture();
        UUID adminRoleId = jdbcTemplate.queryForObject(
                "SELECT id FROM roles WHERE code = 'ADMIN'",
                UUID.class
        );
        jdbcTemplate.update(
                "INSERT INTO membership_roles (membership_id, role_id) VALUES (?, ?)",
                fixture.membershipId(),
                adminRoleId
        );

        WorkspaceInvitationInvariantException exception = assertThrows(
                WorkspaceInvitationInvariantException.class,
                () -> acceptanceService.acceptInvitation(
                        fixture.workspace().getId(),
                        fixture.invitedUser().getId(),
                        fixture.rawToken()
                )
        );

        assertEquals(
                InvariantReason.INVITED_MEMBERSHIP_HAS_ROLES,
                exception.getReason()
        );
        assertEquals("PENDING", invitationStatus(fixture.invitationId()));
        assertEquals("INVITED", stringQuery(
                "SELECT status FROM workspace_memberships WHERE id = ?",
                fixture.membershipId()
        ));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM membership_roles WHERE membership_id = ?",
                fixture.membershipId()
        ));
        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM membership_roles mr
                JOIN roles r ON r.id = mr.role_id
                WHERE mr.membership_id = ? AND r.code = 'ADMIN'
                """,
                fixture.membershipId()
        ));
        assertEquals(0, count(
                """
                SELECT COUNT(*)
                FROM audit_logs
                WHERE workspace_id = ? AND action = ?
                """,
                fixture.workspace().getId(),
                ACCEPTED_ACTION
        ));
    }

    @Test
    void shouldSerializeAcceptanceWithExpiredInvitationReplacement() throws Exception {
        Fixture fixture = createFixture();
        jdbcTemplate.update(
                """
                UPDATE workspace_member_invitations
                SET created_at = CURRENT_TIMESTAMP - INTERVAL '8 days',
                    expires_at = CURRENT_TIMESTAMP - INTERVAL '1 day'
                WHERE id = ?
                """,
                fixture.invitationId()
        );

        int workerCount = 2;
        CountDownLatch ready = new CountDownLatch(workerCount);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(workerCount);

        try {
            Future<Boolean> accept = executor.submit(() -> {
                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException(
                            "Timed out waiting for concurrent start"
                    );
                }

                try {
                    acceptanceService.acceptInvitation(
                            fixture.workspace().getId(),
                            fixture.invitedUser().getId(),
                            fixture.rawToken()
                    );
                    return true;
                } catch (InvalidWorkspaceMemberInvitationException exception) {
                    assertTrue(
                            exception.getReason() == Reason.EXPIRED
                                    || exception.getReason() == Reason.REVOKED,
                            "Unexpected rejection reason: " + exception.getReason()
                    );
                    return false;
                }
            });

            Future<Boolean> replace = executor.submit(() -> {
                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException(
                            "Timed out waiting for concurrent start"
                    );
                }

                invitationService.createInvitation(
                        fixture.workspace().getId(),
                        fixture.invitedUser().getEmail(),
                        fixture.inviter().getId()
                );
                return true;
            });

            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();

            assertFalse(
                    accept.get(30, TimeUnit.SECONDS),
                    "An expired invitation must never be accepted"
            );
            assertTrue(
                    replace.get(30, TimeUnit.SECONDS),
                    "Expired invitation replacement must succeed"
            );
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }

        assertEquals("REVOKED", invitationStatus(fixture.invitationId()));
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
                WHERE workspace_id = ? AND invited_user_id = ?
                """,
                fixture.workspace().getId(),
                fixture.invitedUser().getId()
        ));
        assertEquals("INVITED", stringQuery(
                "SELECT status FROM workspace_memberships WHERE id = ?",
                fixture.membershipId()
        ));
        assertEquals(0, count(
                """
                SELECT COUNT(*)
                FROM audit_logs
                WHERE workspace_id = ? AND action = ?
                """,
                fixture.workspace().getId(),
                ACCEPTED_ACTION
        ));
        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM audit_logs
                WHERE workspace_id = ? AND action = 'WORKSPACE_MEMBER_INVITED'
                """,
                fixture.workspace().getId()
        ));
    }

    @Test
    void shouldSerializeMembershipRevocationWithInvitationCreation() throws Exception {
        Fixture fixture = createFixture();
        jdbcTemplate.update(
                """
                UPDATE workspace_member_invitations
                SET created_at = CURRENT_TIMESTAMP - INTERVAL '8 days',
                    expires_at = CURRENT_TIMESTAMP - INTERVAL '1 day'
                WHERE id = ?
                """,
                fixture.invitationId()
        );

        int workerCount = 2;
        CountDownLatch ready = new CountDownLatch(workerCount);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(workerCount);
        TransactionTemplate transactionTemplate =
                new TransactionTemplate(transactionManager);

        try {
            Future<Boolean> creation = executor.submit(() -> {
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
                } catch (WorkspaceAccessDeniedException exception) {
                    return false;
                }
            });

            Future<Void> revocation = executor.submit(() -> {
                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException(
                            "Timed out waiting for concurrent start"
                    );
                }

                transactionTemplate.executeWithoutResult(status -> {
                    workspaceRepository.findByIdForUpdate(
                            fixture.workspace().getId()
                    );
                    WorkspaceMembership inviterMembership = membershipRepository
                            .findByWorkspaceAndUserForUpdate(
                                    fixture.workspace().getId(),
                                    fixture.inviter().getId()
                            )
                            .orElseThrow();
                    inviterMembership.remove();
                    membershipRepository.flush();
                });
                return null;
            });

            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();

            boolean creationSucceeded = creation.get(30, TimeUnit.SECONDS);
            revocation.get(30, TimeUnit.SECONDS);

            assertEquals("REMOVED", stringQuery(
                    """
                    SELECT status
                    FROM workspace_memberships
                    WHERE workspace_id = ? AND user_id = ?
                    """,
                    fixture.workspace().getId(),
                    fixture.inviter().getId()
            ));

            if (creationSucceeded) {
                assertEquals("REVOKED", invitationStatus(fixture.invitationId()));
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
            } else {
                assertEquals("PENDING", invitationStatus(fixture.invitationId()));
                assertEquals(1, count(
                        """
                        SELECT COUNT(*)
                        FROM workspace_member_invitations
                        WHERE workspace_id = ? AND invited_user_id = ?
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
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    private void assertRejected(Reason expectedReason, Fixture fixture) {
        InvalidWorkspaceMemberInvitationException exception = assertThrows(
                InvalidWorkspaceMemberInvitationException.class,
                () -> acceptanceService.acceptInvitation(
                        fixture.workspace().getId(),
                        fixture.invitedUser().getId(),
                        fixture.rawToken()
                )
        );

        assertEquals(expectedReason, exception.getReason());
    }

    private void assertNoAcceptanceSideEffects(Fixture fixture) {
        assertEquals("PENDING", invitationStatus(fixture.invitationId()));
        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM workspace_member_invitations
                WHERE id = ?
                  AND accepted_at IS NULL
                  AND revoked_at IS NULL
                """,
                fixture.invitationId()
        ));
        assertEquals("INVITED", stringQuery(
                "SELECT status FROM workspace_memberships WHERE id = ?",
                fixture.membershipId()
        ));
        assertEquals(0, count(
                "SELECT COUNT(*) FROM membership_roles WHERE membership_id = ?",
                fixture.membershipId()
        ));
        assertEquals(0, count(
                """
                SELECT COUNT(*)
                FROM audit_logs
                WHERE workspace_id = ? AND action = ?
                """,
                fixture.workspace().getId(),
                ACCEPTED_ACTION
        ));
    }

    private String invitationTargetResponseStatus(Fixture fixture) {
        return stringQuery(
                "SELECT status FROM workspace_memberships WHERE id = ?",
                fixture.membershipId()
        );
    }

    private Fixture createFixture() {
        Workspace workspace = workspaceRepository.saveAndFlush(
                new Workspace(
                        "Acceptance PG Test",
                        "acceptance-pg-" + UUID.randomUUID()
                )
        );
        UserAccount inviter = createActiveUser("acceptance-owner");
        UserAccount invitedUser = createActiveUser("acceptance-invited");

        Role ownerRole = roleRepository.findByCode("OWNER").orElseThrow();
        WorkspaceMembership ownerMembership =
                new WorkspaceMembership(workspace, inviter);
        ownerMembership.assignRole(ownerRole);
        membershipRepository.saveAndFlush(ownerMembership);

        WorkspaceMembership invitedMembership = membershipRepository.saveAndFlush(
                WorkspaceMembership.invited(workspace, invitedUser)
        );

        String rawToken = "raw-acceptance-token-" + UUID.randomUUID();
        WorkspaceMemberInvitation invitation = invitationRepository.saveAndFlush(
                new WorkspaceMemberInvitation(
                        workspace,
                        invitedUser,
                        inviter,
                        tokenGenerator.hashToken(rawToken),
                        Instant.now().minus(Duration.ofHours(1)),
                        Instant.now().plus(Duration.ofDays(6))
                )
        );

        return new Fixture(
                workspace,
                inviter,
                invitedUser,
                invitedMembership.getId(),
                invitation.getId(),
                rawToken
        );
    }

    private UserAccount createActiveUser(String prefix) {
        UserAccount user = new UserAccount(
                prefix + "-" + UUID.randomUUID() + "@example.test",
                "Acceptance " + prefix,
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

    private record Fixture(
            Workspace workspace,
            UserAccount inviter,
            UserAccount invitedUser,
            UUID membershipId,
            UUID invitationId,
            String rawToken
    ) {
    }
}
