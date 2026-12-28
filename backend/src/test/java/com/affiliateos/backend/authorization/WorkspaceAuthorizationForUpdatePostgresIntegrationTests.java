package com.affiliateos.backend.authorization;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.application.WorkspaceMemberManagementService;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.IllegalTransactionStateException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/*
 * Q-11: real-database proof of the locked write-authorization protocol
 * (Workspace lock -> requirePermissionForUpdate on the locked actor
 * membership) against concurrent revocation of the actor's permission.
 */
@SpringBootTest
@Testcontainers
class WorkspaceAuthorizationForUpdatePostgresIntegrationTests {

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
    private WorkspaceAuthorizationService authorizationService;

    @Autowired
    private WorkspaceMemberManagementService managementService;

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
    void shouldDenyWriteWhenActorPermissionWasRevokedFirst() throws Exception {
        Workspace workspace = createWorkspace("revoke-first-q11");
        UserAccount owner = createActiveUser("owner");
        createMembership(workspace, owner, "OWNER");
        UserAccount admin = createActiveUser("admin");
        createMembership(workspace, admin, "ADMIN");
        UserAccount member = createActiveUser("member");
        createMembership(workspace, member, "MEMBER");

        installAuditDelayTrigger();
        try {
            ExecutorService executor = Executors.newFixedThreadPool(2);
            try {
                Future<Throwable> revokeResult = executor.submit(() -> {
                    try {
                        managementService.updateRoles(
                                workspace.getId(),
                                owner.getId(),
                                admin.getId(),
                                List.of("MEMBER")
                        );
                        return null;
                    } catch (Throwable throwable) {
                        return throwable;
                    }
                });

                awaitAuditSleep();
                Future<Throwable> writeResult = executor.submit(() -> {
                    try {
                        managementService.suspendMember(
                                workspace.getId(),
                                admin.getId(),
                                member.getId()
                        );
                        return null;
                    } catch (Throwable throwable) {
                        return throwable;
                    }
                });

                assertNull(revokeResult.get(20, TimeUnit.SECONDS));
                assertInstanceOf(
                        WorkspaceAccessDeniedException.class,
                        writeResult.get(20, TimeUnit.SECONDS)
                );
            } finally {
                executor.shutdownNow();
                executor.awaitTermination(5, TimeUnit.SECONDS);
            }
        } finally {
            dropAuditDelayTrigger();
        }

        assertEquals(Set.of("MEMBER"), roleCodesOf(workspace.getId(), admin.getId()));
        assertEquals("ACTIVE", membershipStatus(workspace.getId(), member.getId()));
        assertEquals(1, auditCount(
                workspace.getId(), "WORKSPACE_MEMBER_ROLES_UPDATED"));
        assertEquals(0, auditCount(
                workspace.getId(), "WORKSPACE_MEMBER_SUSPENDED"));
    }

    @Test
    void shouldHonorWriteAuthorizedBeforeLaterRevocation() throws Exception {
        Workspace workspace = createWorkspace("write-first-q11");
        UserAccount owner = createActiveUser("owner");
        createMembership(workspace, owner, "OWNER");
        UserAccount admin = createActiveUser("admin");
        createMembership(workspace, admin, "ADMIN");
        UserAccount member = createActiveUser("member");
        createMembership(workspace, member, "MEMBER");

        installAuditDelayTrigger();
        try {
            ExecutorService executor = Executors.newFixedThreadPool(2);
            try {
                Future<Throwable> writeResult = executor.submit(() -> {
                    try {
                        managementService.suspendMember(
                                workspace.getId(),
                                admin.getId(),
                                member.getId()
                        );
                        return null;
                    } catch (Throwable throwable) {
                        return throwable;
                    }
                });

                awaitAuditSleep();
                Future<Throwable> revokeResult = executor.submit(() -> {
                    try {
                        managementService.updateRoles(
                                workspace.getId(),
                                owner.getId(),
                                admin.getId(),
                                List.of("MEMBER")
                        );
                        return null;
                    } catch (Throwable throwable) {
                        return throwable;
                    }
                });

                assertNull(writeResult.get(20, TimeUnit.SECONDS));
                assertNull(revokeResult.get(20, TimeUnit.SECONDS));
            } finally {
                executor.shutdownNow();
                executor.awaitTermination(5, TimeUnit.SECONDS);
            }
        } finally {
            dropAuditDelayTrigger();
        }

        assertEquals("SUSPENDED", membershipStatus(workspace.getId(), member.getId()));
        assertEquals(Set.of("MEMBER"), roleCodesOf(workspace.getId(), admin.getId()));
        assertEquals(1, auditCount(
                workspace.getId(), "WORKSPACE_MEMBER_SUSPENDED"));
        assertEquals(1, auditCount(
                workspace.getId(), "WORKSPACE_MEMBER_ROLES_UPDATED"));
    }

    @Test
    void shouldDenyWriteAfterActorMembershipIsSuspended() {
        Workspace workspace = createWorkspace("suspended-actor-q11");
        UserAccount owner = createActiveUser("owner");
        createMembership(workspace, owner, "OWNER");
        UserAccount admin = createActiveUser("admin");
        createMembership(workspace, admin, "ADMIN");
        UserAccount member = createActiveUser("member");
        createMembership(workspace, member, "MEMBER");

        managementService.suspendMember(
                workspace.getId(), owner.getId(), admin.getId());

        assertThrows(WorkspaceAccessDeniedException.class, () ->
                managementService.suspendMember(
                        workspace.getId(), admin.getId(), member.getId()));

        assertEquals("SUSPENDED", membershipStatus(workspace.getId(), admin.getId()));
        assertEquals("ACTIVE", membershipStatus(workspace.getId(), member.getId()));
        assertEquals(1, auditCount(
                workspace.getId(), "WORKSPACE_MEMBER_SUSPENDED"));
    }

    @Test
    void shouldRequireAnActiveTransactionForTheLockedPermissionCheck() {
        Workspace workspace = createWorkspace("tx-required-q11");
        UserAccount owner = createActiveUser("owner");
        createMembership(workspace, owner, "OWNER");

        assertThrows(IllegalTransactionStateException.class, () ->
                authorizationService.requirePermissionForUpdate(
                        owner.getId(),
                        workspace.getId(),
                        "workspace:read"
                ));
    }

    private void installAuditDelayTrigger() {
        dropAuditDelayTrigger();
        jdbcTemplate.execute("""
                CREATE OR REPLACE FUNCTION test_delay_audit_q11()
                RETURNS TRIGGER AS $$
                BEGIN
                    PERFORM pg_sleep(1.5);
                    RETURN NEW;
                END;
                $$ LANGUAGE plpgsql
                """);
        jdbcTemplate.execute("""
                CREATE TRIGGER test_delay_audit_q11_trigger
                BEFORE INSERT ON audit_logs
                FOR EACH ROW
                EXECUTE FUNCTION test_delay_audit_q11()
                """);
    }

    private void dropAuditDelayTrigger() {
        jdbcTemplate.execute("DROP TRIGGER IF EXISTS test_delay_audit_q11_trigger ON audit_logs");
        jdbcTemplate.execute("DROP FUNCTION IF EXISTS test_delay_audit_q11()");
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
                        "Authorization " + prefix,
                        prefix + "-" + UUID.randomUUID()
                )
        );
    }

    private UserAccount createActiveUser(String prefix) {
        UserAccount user = new UserAccount(
                prefix + "-" + UUID.randomUUID() + "@example.test",
                "Authorization " + prefix,
                passwordEncoder.encode("Test-Password-123!")
        );
        user.markEmailVerified();
        return userAccountRepository.saveAndFlush(user);
    }

    private WorkspaceMembership createMembership(
            Workspace workspace,
            UserAccount user,
            String... roleCodes
    ) {
        WorkspaceMembership membership = new WorkspaceMembership(workspace, user);
        for (String roleCode : roleCodes) {
            Role role = roleRepository.findByCode(roleCode).orElseThrow();
            membership.assignRole(role);
        }
        return membershipRepository.saveAndFlush(membership);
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
