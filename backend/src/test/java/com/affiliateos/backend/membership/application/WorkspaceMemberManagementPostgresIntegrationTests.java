package com.affiliateos.backend.membership.application;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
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
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Testcontainers
class WorkspaceMemberManagementPostgresIntegrationTests {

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
    void shouldRejectLastOwnerSelfLeaveAndRollBack() {
        Workspace workspace = createWorkspace("leave-last");
        UserAccount owner = createActiveUser("owner");
        createMembership(workspace, owner, "OWNER");

        assertThrows(LastWorkspaceOwnerProtectionException.class, () ->
                managementService.removeMember(
                        workspace.getId(), owner.getId(), owner.getId()));

        assertEquals("ACTIVE", membershipStatus(workspace.getId(), owner.getId()));
        assertEquals(Set.of("OWNER"), roleCodesOf(workspace.getId(), owner.getId()));
        assertEquals(0, auditCount(workspace.getId(), "WORKSPACE_MEMBER_LEFT"));
    }

    @Test
    void shouldRejectLastOwnerSelfDemotionAndRollBack() {
        Workspace workspace = createWorkspace("demote-last");
        UserAccount owner = createActiveUser("owner");
        createMembership(workspace, owner, "OWNER");

        assertThrows(LastWorkspaceOwnerProtectionException.class, () ->
                managementService.updateRoles(
                        workspace.getId(),
                        owner.getId(),
                        owner.getId(),
                        List.of("MEMBER")
                ));

        assertEquals("ACTIVE", membershipStatus(workspace.getId(), owner.getId()));
        assertEquals(Set.of("OWNER"), roleCodesOf(workspace.getId(), owner.getId()));
        assertEquals(0, auditCount(workspace.getId(), "WORKSPACE_MEMBER_ROLES_UPDATED"));
    }

    @Test
    void shouldRejectOperationsWhenTheOnlyOtherOwnerUserIsDisabled() {
        Workspace workspace = createWorkspace("disabled-co-owner");
        UserAccount activeOwner = createActiveUser("active-owner");
        createMembership(workspace, activeOwner, "OWNER");
        UserAccount disabledOwner = createActiveUser("disabled-owner");
        createMembership(workspace, disabledOwner, "OWNER");
        disabledOwner.disable();
        userAccountRepository.saveAndFlush(disabledOwner);

        assertThrows(LastWorkspaceOwnerProtectionException.class, () ->
                managementService.updateRoles(
                        workspace.getId(),
                        activeOwner.getId(),
                        activeOwner.getId(),
                        List.of("MEMBER")
                ));
        assertThrows(LastWorkspaceOwnerProtectionException.class, () ->
                managementService.removeMember(
                        workspace.getId(),
                        activeOwner.getId(),
                        activeOwner.getId()
                ));

        assertEquals("ACTIVE", membershipStatus(workspace.getId(), activeOwner.getId()));
        assertEquals(Set.of("OWNER"), roleCodesOf(workspace.getId(), activeOwner.getId()));
        assertEquals(0, auditCount(workspace.getId(), "WORKSPACE_MEMBER_ROLES_UPDATED"));
        assertEquals(0, auditCount(workspace.getId(), "WORKSPACE_MEMBER_LEFT"));
    }

    @Test
    void shouldAllowRemovingUnrelatedMemberWhenWorkspaceHasNoEffectiveOwner() {
        Workspace workspace = createWorkspace("zero-owner");
        UserAccount disabledOwner = createActiveUser("disabled-owner");
        createMembership(workspace, disabledOwner, "OWNER");
        disabledOwner.disable();
        userAccountRepository.saveAndFlush(disabledOwner);

        UserAccount admin = createActiveUser("admin");
        createMembership(workspace, admin, "ADMIN");
        UserAccount member = createActiveUser("member");
        createMembership(workspace, member, "MEMBER");

        assertEquals(0, membershipRepository
                .countEffectiveActiveOwnersByWorkspaceId(workspace.getId()));

        WorkspaceMembershipResponse response = managementService.removeMember(
                workspace.getId(), admin.getId(), member.getId());

        assertEquals("REMOVED", response.status());
        assertEquals("REMOVED", membershipStatus(workspace.getId(), member.getId()));
        assertEquals(1, auditCount(workspace.getId(), "WORKSPACE_MEMBER_REMOVED"));
    }

    @Test
    void shouldAuditRoleUpdateOnceAndSkipNoOp() {
        Workspace workspace = createWorkspace("roles-audit");
        UserAccount owner = createActiveUser("owner");
        UserAccount target = createActiveUser("target");
        createMembership(workspace, owner, "OWNER");
        WorkspaceMembership targetMembership =
                createMembership(workspace, target, "MEMBER");

        WorkspaceMembershipResponse response = managementService.updateRoles(
                workspace.getId(),
                owner.getId(),
                target.getId(),
                List.of("ADMIN", "MEMBER")
        );

        assertEquals("ACTIVE", response.status());
        assertEquals(2, response.roles().size());
        assertEquals(Set.of("ADMIN", "MEMBER"), roleCodesOf(workspace.getId(), target.getId()));
        assertEquals(1, count("""
                SELECT COUNT(*)
                FROM audit_logs
                WHERE workspace_id = ?
                  AND action = 'WORKSPACE_MEMBER_ROLES_UPDATED'
                  AND resource_type = 'WORKSPACE_MEMBERSHIP'
                  AND resource_id = ?
                  AND metadata ->> 'targetUserId' = ?
                  AND metadata -> 'rolesBefore' = '["MEMBER"]'::jsonb
                  AND metadata -> 'rolesAfter' = '["ADMIN","MEMBER"]'::jsonb
                  AND (SELECT COUNT(*) FROM jsonb_object_keys(metadata)) = 3
                """,
                workspace.getId(),
                targetMembership.getId().toString(),
                target.getId().toString()));

        WorkspaceMembershipResponse noOp = managementService.updateRoles(
                workspace.getId(),
                owner.getId(),
                target.getId(),
                List.of("MEMBER", "ADMIN")
        );

        assertEquals("ACTIVE", noOp.status());
        assertEquals(Set.of("ADMIN", "MEMBER"), roleCodesOf(workspace.getId(), target.getId()));
        assertEquals(1, auditCount(workspace.getId(), "WORKSPACE_MEMBER_ROLES_UPDATED"));
    }

    @Test
    void shouldRejectAdminSuspendingOwner() {
        Workspace workspace = createWorkspace("admin-owner");
        UserAccount owner = createActiveUser("owner");
        createMembership(workspace, owner, "OWNER");
        UserAccount admin = createActiveUser("admin");
        createMembership(workspace, admin, "ADMIN");

        assertThrows(WorkspaceAccessDeniedException.class, () ->
                managementService.suspendMember(
                        workspace.getId(), admin.getId(), owner.getId()));

        assertEquals("ACTIVE", membershipStatus(workspace.getId(), owner.getId()));
        assertEquals(0, auditCount(workspace.getId(), "WORKSPACE_MEMBER_SUSPENDED"));
    }

    @Test
    void shouldRejectSelfLeaveInSuspendedWorkspace() {
        Workspace workspace = createWorkspace("suspended-leave");
        UserAccount member = createActiveUser("member");
        createMembership(workspace, member, "MEMBER");
        workspace.suspend();
        workspaceRepository.saveAndFlush(workspace);

        assertThrows(WorkspaceAccessDeniedException.class, () ->
                managementService.removeMember(
                        workspace.getId(), member.getId(), member.getId()));

        assertEquals("ACTIVE", membershipStatus(workspace.getId(), member.getId()));
        assertEquals(0, auditCount(workspace.getId(), "WORKSPACE_MEMBER_LEFT"));
    }

    @Test
    void shouldSerializeConcurrentOwnerSuspensions() throws Exception {
        Workspace workspace = createWorkspace("concurrent-owners");
        UserAccount ownerA = createActiveUser("owner-a");
        UserAccount ownerB = createActiveUser("owner-b");
        createMembership(workspace, ownerA, "OWNER");
        createMembership(workspace, ownerB, "OWNER");

        List<Throwable> results = runConcurrently(
                () -> {
                    managementService.suspendMember(
                            workspace.getId(), ownerA.getId(), ownerB.getId());
                    return null;
                },
                () -> {
                    managementService.suspendMember(
                            workspace.getId(), ownerB.getId(), ownerA.getId());
                    return null;
                }
        );

        long successes = results.stream().filter(result -> result == null).count();
        assertEquals(1, successes);
        assertEquals(1, results.stream().filter(result -> result != null).count());
        assertEquals(1, membershipRepository
                .countEffectiveActiveOwnersByWorkspaceId(workspace.getId()));

        String statusA = membershipStatus(workspace.getId(), ownerA.getId());
        String statusB = membershipStatus(workspace.getId(), ownerB.getId());
        assertTrue(("SUSPENDED".equals(statusA) && "ACTIVE".equals(statusB))
                || ("ACTIVE".equals(statusA) && "SUSPENDED".equals(statusB)));
        assertEquals(1, auditCount(workspace.getId(), "WORKSPACE_MEMBER_SUSPENDED"));
    }

    @Test
    void shouldSerializeConcurrentIdenticalRoleUpdates() throws Exception {
        Workspace workspace = createWorkspace("concurrent-roles");
        UserAccount owner = createActiveUser("owner");
        UserAccount target = createActiveUser("target");
        createMembership(workspace, owner, "OWNER");
        createMembership(workspace, target, "MEMBER");

        List<Throwable> results = runConcurrently(
                () -> {
                    managementService.updateRoles(
                            workspace.getId(),
                            owner.getId(),
                            target.getId(),
                            List.of("ADMIN", "MEMBER")
                    );
                    return null;
                },
                () -> {
                    managementService.updateRoles(
                            workspace.getId(),
                            owner.getId(),
                            target.getId(),
                            List.of("ADMIN", "MEMBER")
                    );
                    return null;
                }
        );

        assertTrue(results.stream().allMatch(result -> result == null));
        assertEquals(Set.of("ADMIN", "MEMBER"), roleCodesOf(workspace.getId(), target.getId()));
        assertEquals(1, auditCount(workspace.getId(), "WORKSPACE_MEMBER_ROLES_UPDATED"));
    }

    @Test
    void shouldSerializeConcurrentOwnerRemovals() throws Exception {
        Workspace workspace = createWorkspace("concurrent-remove-owners");
        UserAccount ownerA = createActiveUser("owner-a");
        UserAccount ownerB = createActiveUser("owner-b");
        createMembership(workspace, ownerA, "OWNER");
        createMembership(workspace, ownerB, "OWNER");

        List<Throwable> results = runConcurrently(
                () -> {
                    managementService.removeMember(
                            workspace.getId(), ownerA.getId(), ownerB.getId());
                    return null;
                },
                () -> {
                    managementService.removeMember(
                            workspace.getId(), ownerB.getId(), ownerA.getId());
                    return null;
                }
        );

        long successes = results.stream().filter(result -> result == null).count();
        assertEquals(1, successes);
        assertEquals(1, results.stream().filter(result -> result != null).count());
        assertEquals(1, membershipRepository
                .countEffectiveActiveOwnersByWorkspaceId(workspace.getId()));

        String statusA = membershipStatus(workspace.getId(), ownerA.getId());
        String statusB = membershipStatus(workspace.getId(), ownerB.getId());
        assertTrue(("REMOVED".equals(statusA) && "ACTIVE".equals(statusB))
                || ("ACTIVE".equals(statusA) && "REMOVED".equals(statusB)));
        assertEquals(1, auditCount(workspace.getId(), "WORKSPACE_MEMBER_REMOVED"));
        assertEquals(0, auditCount(workspace.getId(), "WORKSPACE_MEMBER_SUSPENDED"));
        assertEquals(0, auditCount(workspace.getId(), "WORKSPACE_MEMBER_LEFT"));
    }

    @Test
    void shouldRejectAdminGrantingAdminRole() {
        Workspace workspace = createWorkspace("admin-grant-admin");
        UserAccount owner = createActiveUser("owner");
        createMembership(workspace, owner, "OWNER");
        UserAccount admin = createActiveUser("admin");
        createMembership(workspace, admin, "ADMIN");
        UserAccount member = createActiveUser("member");
        createMembership(workspace, member, "MEMBER");

        assertThrows(WorkspaceAccessDeniedException.class, () ->
                managementService.updateRoles(
                        workspace.getId(),
                        admin.getId(),
                        member.getId(),
                        List.of("ADMIN", "MEMBER")
                ));

        assertEquals(Set.of("MEMBER"), roleCodesOf(workspace.getId(), member.getId()));
        assertEquals(0, auditCount(workspace.getId(), "WORKSPACE_MEMBER_ROLES_UPDATED"));
    }

    @Test
    void shouldRejectAdminManagingPrivilegedTargets() {
        Workspace workspace = createWorkspace("admin-privileged");
        UserAccount owner = createActiveUser("owner");
        createMembership(workspace, owner, "OWNER");
        UserAccount admin = createActiveUser("admin");
        createMembership(workspace, admin, "ADMIN");
        UserAccount otherAdmin = createActiveUser("other-admin");
        createMembership(workspace, otherAdmin, "ADMIN");

        assertThrows(WorkspaceAccessDeniedException.class, () ->
                managementService.removeMember(
                        workspace.getId(), admin.getId(), owner.getId()));
        assertThrows(WorkspaceAccessDeniedException.class, () ->
                managementService.removeMember(
                        workspace.getId(), admin.getId(), otherAdmin.getId()));
        assertThrows(WorkspaceAccessDeniedException.class, () ->
                managementService.updateRoles(
                        workspace.getId(),
                        admin.getId(),
                        owner.getId(),
                        List.of("MEMBER")
                ));
        assertThrows(WorkspaceAccessDeniedException.class, () ->
                managementService.updateRoles(
                        workspace.getId(),
                        admin.getId(),
                        otherAdmin.getId(),
                        List.of("MEMBER")
                ));

        assertEquals("ACTIVE", membershipStatus(workspace.getId(), owner.getId()));
        assertEquals("ACTIVE", membershipStatus(workspace.getId(), otherAdmin.getId()));
        assertEquals(Set.of("OWNER"), roleCodesOf(workspace.getId(), owner.getId()));
        assertEquals(Set.of("ADMIN"), roleCodesOf(workspace.getId(), otherAdmin.getId()));
        assertEquals(0, auditCount(workspace.getId(), "WORKSPACE_MEMBER_REMOVED"));
        assertEquals(0, auditCount(workspace.getId(), "WORKSPACE_MEMBER_ROLES_UPDATED"));
    }

    private List<Throwable> runConcurrently(
            Callable<Void> first,
            Callable<Void> second
    ) throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<Throwable> firstResult = executor.submit(() -> {
                ready.countDown();
                start.await();
                try {
                    first.call();
                    return null;
                } catch (Throwable throwable) {
                    return throwable;
                }
            });
            Future<Throwable> secondResult = executor.submit(() -> {
                ready.countDown();
                start.await();
                try {
                    second.call();
                    return null;
                } catch (Throwable throwable) {
                    return throwable;
                }
            });

            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            List<Throwable> results = new ArrayList<>();
            results.add(firstResult.get(15, TimeUnit.SECONDS));
            results.add(secondResult.get(15, TimeUnit.SECONDS));
            return results;
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    private Workspace createWorkspace(String prefix) {
        return workspaceRepository.saveAndFlush(
                new Workspace(
                        "Membership " + prefix,
                        prefix + "-" + UUID.randomUUID()
                )
        );
    }

    private UserAccount createActiveUser(String prefix) {
        UserAccount user = new UserAccount(
                prefix + "-" + UUID.randomUUID() + "@example.test",
                "Membership " + prefix,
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
