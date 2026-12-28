package com.affiliateos.backend.membership.application;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.membership.web.WorkspaceMemberInvitationCreatedResponse;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.Timestamp;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Testcontainers
class WorkspaceMemberInvitationRevocationServicePostgresIntegrationTests {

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
    private WorkspaceMemberInvitationRevocationService revocationService;

    @Autowired
    private WorkspaceMemberInvitationAcceptanceService acceptanceService;

    @Autowired
    private WorkspaceMemberInvitationService invitationService;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private WorkspaceMembershipRepository membershipRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void shouldSerializeRevokeBeforeAccept() throws Exception {
        Workspace workspace = createWorkspace("revoke-first");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount invited = createActiveUser("invited");
        WorkspaceMemberInvitationCreatedResponse invitation =
                invite(workspace, owner, invited);

        installAuditDelayTrigger();
        try {
            ExecutorService executor = Executors.newFixedThreadPool(2);
            try {
                Future<Throwable> revokeResult = executor.submit(() -> {
                    try {
                        revocationService.revokeInvitation(
                                workspace.getId(),
                                owner.getId(),
                                invitation.invitationId()
                        );
                        return null;
                    } catch (Throwable throwable) {
                        return throwable;
                    }
                });

                awaitAuditSleep();
                Future<Throwable> acceptResult = executor.submit(() -> {
                    try {
                        acceptanceService.acceptInvitation(
                                workspace.getId(),
                                invited.getId(),
                                invitation.token()
                        );
                        return null;
                    } catch (Throwable throwable) {
                        return throwable;
                    }
                });

                assertNull(revokeResult.get(20, TimeUnit.SECONDS));
                Throwable acceptFailure = acceptResult.get(20, TimeUnit.SECONDS);
                assertInstanceOf(
                        InvalidWorkspaceMemberInvitationException.class,
                        acceptFailure
                );
            } finally {
                executor.shutdownNow();
                executor.awaitTermination(5, TimeUnit.SECONDS);
            }
        } finally {
            dropAuditDelayTrigger();
        }

        assertEquals("REVOKED", invitationStatus(invitation.invitationId()));
        assertEquals("INVITED", membershipStatus(workspace.getId(), invited.getId()));
        assertEquals(1, auditCount(
                workspace.getId(), "WORKSPACE_MEMBER_INVITATION_REVOKED"));
        assertEquals(0, auditCount(
                workspace.getId(), "WORKSPACE_MEMBER_INVITATION_ACCEPTED"));
    }

    @Test
    void shouldSerializeAcceptBeforeRevoke() throws Exception {
        Workspace workspace = createWorkspace("accept-first");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount invited = createActiveUser("invited");
        WorkspaceMemberInvitationCreatedResponse invitation =
                invite(workspace, owner, invited);

        installAuditDelayTrigger();
        try {
            ExecutorService executor = Executors.newFixedThreadPool(2);
            try {
                Future<Throwable> acceptResult = executor.submit(() -> {
                    try {
                        acceptanceService.acceptInvitation(
                                workspace.getId(),
                                invited.getId(),
                                invitation.token()
                        );
                        return null;
                    } catch (Throwable throwable) {
                        return throwable;
                    }
                });

                awaitAuditSleep();
                Future<Throwable> revokeResult = executor.submit(() -> {
                    try {
                        revocationService.revokeInvitation(
                                workspace.getId(),
                                owner.getId(),
                                invitation.invitationId()
                        );
                        return null;
                    } catch (Throwable throwable) {
                        return throwable;
                    }
                });

                assertNull(acceptResult.get(20, TimeUnit.SECONDS));
                Throwable revokeFailure = revokeResult.get(20, TimeUnit.SECONDS);
                assertInstanceOf(
                        WorkspaceMemberInvitationNotPendingException.class,
                        revokeFailure
                );
            } finally {
                executor.shutdownNow();
                executor.awaitTermination(5, TimeUnit.SECONDS);
            }
        } finally {
            dropAuditDelayTrigger();
        }

        assertEquals("ACCEPTED", invitationStatus(invitation.invitationId()));
        assertEquals("ACTIVE", membershipStatus(workspace.getId(), invited.getId()));
        assertEquals(Set.of("MEMBER"), roleCodesOf(workspace.getId(), invited.getId()));
        assertEquals(1, auditCount(
                workspace.getId(), "WORKSPACE_MEMBER_INVITATION_ACCEPTED"));
        assertEquals(0, auditCount(
                workspace.getId(), "WORKSPACE_MEMBER_INVITATION_REVOKED"));
    }

    @Test
    void shouldRevokeExpiredPendingInvitation() {
        Workspace workspace = createWorkspace("expired-revoke");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount invited = createActiveUser("invited");
        WorkspaceMemberInvitationCreatedResponse invitation =
                invite(workspace, owner, invited);

        jdbcTemplate.update(
                "UPDATE workspace_member_invitations SET created_at = now() - interval '2 hours', expires_at = now() - interval '1 hour' WHERE id = ?",
                invitation.invitationId()
        );
        assertEquals("PENDING", invitationStatus(invitation.invitationId()));

        revocationService.revokeInvitation(
                workspace.getId(), owner.getId(), invitation.invitationId());

        assertEquals("REVOKED", invitationStatus(invitation.invitationId()));
        assertNotNull(jdbcTemplate.queryForObject(
                "SELECT revoked_at FROM workspace_member_invitations WHERE id = ?",
                Timestamp.class,
                invitation.invitationId()
        ));
        assertEquals("INVITED", membershipStatus(workspace.getId(), invited.getId()));
        assertEquals(1, auditCount(
                workspace.getId(), "WORKSPACE_MEMBER_INVITATION_REVOKED"));

        assertThrows(InvalidWorkspaceMemberInvitationException.class, () ->
                acceptanceService.acceptInvitation(
                        workspace.getId(),
                        invited.getId(),
                        invitation.token()
                ));
        assertEquals("INVITED", membershipStatus(workspace.getId(), invited.getId()));
        assertEquals(0, auditCount(
                workspace.getId(), "WORKSPACE_MEMBER_INVITATION_ACCEPTED"));
    }

    @Test
    void shouldRollBackRevocationWhenAuditInsertFails() {
        Workspace workspace = createWorkspace("revoke-audit-fail");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount invited = createActiveUser("invited");
        WorkspaceMemberInvitationCreatedResponse invitation =
                invite(workspace, owner, invited);

        jdbcTemplate.execute("DROP TRIGGER IF EXISTS fail_revoke_audit_trigger ON audit_logs");
        jdbcTemplate.execute("DROP FUNCTION IF EXISTS fail_revoke_audit()");
        jdbcTemplate.execute("""
                CREATE OR REPLACE FUNCTION fail_revoke_audit()
                RETURNS TRIGGER AS $$
                BEGIN
                    RAISE EXCEPTION 'Simulated revoke audit insert failure';
                END;
                $$ LANGUAGE plpgsql
                """);
        jdbcTemplate.execute("""
                CREATE TRIGGER fail_revoke_audit_trigger
                BEFORE INSERT ON audit_logs
                FOR EACH ROW
                EXECUTE FUNCTION fail_revoke_audit()
                """);
        try {
            assertThrows(RuntimeException.class, () ->
                    revocationService.revokeInvitation(
                            workspace.getId(),
                            owner.getId(),
                            invitation.invitationId()
                    ));
        } finally {
            jdbcTemplate.execute("DROP TRIGGER IF EXISTS fail_revoke_audit_trigger ON audit_logs");
            jdbcTemplate.execute("DROP FUNCTION IF EXISTS fail_revoke_audit()");
        }

        assertEquals("PENDING", invitationStatus(invitation.invitationId()));
        assertNull(jdbcTemplate.queryForObject(
                "SELECT revoked_at FROM workspace_member_invitations WHERE id = ?",
                Timestamp.class,
                invitation.invitationId()
        ));
        assertEquals("INVITED", membershipStatus(workspace.getId(), invited.getId()));
        assertEquals(0, auditCount(
                workspace.getId(), "WORKSPACE_MEMBER_INVITATION_REVOKED"));
    }

    @Test
    void shouldRejectRevocationWithoutMembersInvitePermission() {
        Workspace workspace = createWorkspace("revoke-permission");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount member = createActiveUser("member");
        createMembership(member, workspace, "MEMBER");
        UserAccount invited = createActiveUser("invited");
        WorkspaceMemberInvitationCreatedResponse invitation =
                invite(workspace, owner, invited);

        assertThrows(WorkspaceAccessDeniedException.class, () ->
                revocationService.revokeInvitation(
                        workspace.getId(), member.getId(), invitation.invitationId()));

        assertEquals("PENDING", invitationStatus(invitation.invitationId()));
        assertEquals("INVITED", membershipStatus(workspace.getId(), invited.getId()));
        assertEquals(0, auditCount(
                workspace.getId(), "WORKSPACE_MEMBER_INVITATION_REVOKED"));
    }

    @Test
    void shouldRejectRevokingAcceptedInvitation() {
        Workspace workspace = createWorkspace("revoke-accepted");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount invited = createActiveUser("invited");
        WorkspaceMemberInvitationCreatedResponse invitation =
                invite(workspace, owner, invited);

        acceptanceService.acceptInvitation(
                workspace.getId(), invited.getId(), invitation.token());

        assertThrows(WorkspaceMemberInvitationNotPendingException.class, () ->
                revocationService.revokeInvitation(
                        workspace.getId(), owner.getId(), invitation.invitationId()));

        assertEquals("ACCEPTED", invitationStatus(invitation.invitationId()));
        assertEquals(1, auditCount(
                workspace.getId(), "WORKSPACE_MEMBER_INVITATION_ACCEPTED"));
        assertEquals(0, auditCount(
                workspace.getId(), "WORKSPACE_MEMBER_INVITATION_REVOKED"));
    }

    private WorkspaceMemberInvitationCreatedResponse invite(
            Workspace workspace,
            UserAccount owner,
            UserAccount invited
    ) {
        return invitationService.createInvitation(
                workspace.getId(),
                invited.getEmail(),
                owner.getId()
        );
    }

    private void installAuditDelayTrigger() {
        dropAuditDelayTrigger();
        jdbcTemplate.execute("""
                CREATE OR REPLACE FUNCTION test_delay_audit()
                RETURNS TRIGGER AS $$
                BEGIN
                    PERFORM pg_sleep(1.5);
                    RETURN NEW;
                END;
                $$ LANGUAGE plpgsql
                """);
        jdbcTemplate.execute("""
                CREATE TRIGGER test_delay_audit_trigger
                BEFORE INSERT ON audit_logs
                FOR EACH ROW
                EXECUTE FUNCTION test_delay_audit()
                """);
    }

    private void dropAuditDelayTrigger() {
        jdbcTemplate.execute("DROP TRIGGER IF EXISTS test_delay_audit_trigger ON audit_logs");
        jdbcTemplate.execute("DROP FUNCTION IF EXISTS test_delay_audit()");
    }

    private void awaitAuditSleep() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            Integer sleeping = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM pg_stat_activity WHERE wait_event_type = 'Timeout' AND wait_event = 'PgSleep'",
                    Integer.class
            );
            if (sleeping != null && sleeping > 0) {
                return;
            }
            Thread.sleep(50);
        }
        fail("Timed out waiting for the audit insert trigger to block.");
    }

    private Workspace createWorkspace(String prefix) {
        return workspaceRepository.saveAndFlush(
                new Workspace(
                        "Revocation " + prefix,
                        prefix + "-" + UUID.randomUUID()
                )
        );
    }

    private UserAccount createActiveUser(String prefix) {
        UserAccount user = new UserAccount(
                prefix + "-" + UUID.randomUUID() + "@example.test",
                "Revocation " + prefix,
                passwordEncoder.encode("Test-Password-123!")
        );
        user.markEmailVerified();
        return userAccountRepository.saveAndFlush(user);
    }

    private WorkspaceMembership createMembership(
            UserAccount user,
            Workspace workspace,
            String... roleCodes
    ) {
        WorkspaceMembership membership = new WorkspaceMembership(workspace, user);
        for (String roleCode : roleCodes) {
            Role role = roleRepository.findByCode(roleCode).orElseThrow();
            membership.assignRole(role);
        }
        return membershipRepository.saveAndFlush(membership);
    }

    private String invitationStatus(UUID invitationId) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM workspace_member_invitations WHERE id = ?",
                String.class,
                invitationId
        );
    }

    private String membershipStatus(UUID workspaceId, UUID userId) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM workspace_memberships WHERE workspace_id = ? AND user_id = ?",
                String.class,
                workspaceId,
                userId
        );
    }

    private Set<String> roleCodesOf(UUID workspaceId, UUID userId) {
        return Set.copyOf(jdbcTemplate.queryForList("""
                SELECT r.code
                FROM membership_roles mr
                JOIN roles r ON r.id = mr.role_id
                JOIN workspace_memberships m ON m.id = mr.membership_id
                WHERE m.workspace_id = ?
                  AND m.user_id = ?
                """,
                String.class,
                workspaceId,
                userId));
    }

    private int auditCount(UUID workspaceId, String action) {
        return count(
                "SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = ?",
                workspaceId,
                action
        );
    }

    private int count(String sql, Object... args) {
        Integer result = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return result == null ? 0 : result;
    }
}
