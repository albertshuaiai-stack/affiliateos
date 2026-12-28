package com.affiliateos.backend.authorization;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.workspace.application.WorkspaceQueryService;
import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@Testcontainers
@Transactional
class WorkspaceAuthorizationPostgresIntegrationTests {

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

    private static final String WORKSPACE_READ = "workspace:read";
    private static final String WORKSPACE_DELETE = "workspace:delete";

    @Autowired
    private WorkspaceAuthorizationService authorizationService;

    @Autowired
    private WorkspaceQueryService workspaceQueryService;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private WorkspaceMembershipRepository membershipRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UserAccount owner;
    private Workspace workspace;
    private WorkspaceMembership ownerMembership;

    @BeforeEach
    void setUp() {
        owner = createActiveUser("owner");

        workspace = workspaceRepository.saveAndFlush(
                new Workspace("Authorization Test", "auth-" + UUID.randomUUID())
        );

        ownerMembership = createMembership(owner, workspace, "OWNER");
    }

    @Test
    void shouldAllowOwnerToReadAndDeleteWorkspace() {
        assertDoesNotThrow(() ->
                authorizationService.requirePermission(
                        owner.getId(), workspace.getId(), WORKSPACE_READ
                )
        );

        assertDoesNotThrow(() ->
                authorizationService.requirePermission(
                        owner.getId(), workspace.getId(), WORKSPACE_DELETE
                )
        );
    }

    @Test
    void shouldAllowAdminToReadButDenyOwnerOnlyPermission() {
        UserAccount admin = createActiveUser("admin");
        createMembership(admin, workspace, "ADMIN");

        assertDoesNotThrow(() ->
                authorizationService.requirePermission(
                        admin.getId(), workspace.getId(), WORKSPACE_READ
                )
        );

        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> authorizationService.requirePermission(
                        admin.getId(), workspace.getId(), WORKSPACE_DELETE
                )
        );
    }

    @Test
    void shouldAllowMemberToReadButDenyOwnerOnlyPermission() {
        UserAccount member = createActiveUser("member");
        createMembership(member, workspace, "MEMBER");

        assertDoesNotThrow(() ->
                authorizationService.requirePermission(
                        member.getId(), workspace.getId(), WORKSPACE_READ
                )
        );

        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> authorizationService.requirePermission(
                        member.getId(), workspace.getId(), WORKSPACE_DELETE
                )
        );
    }

    @Test
    void shouldDenyAccessToAnotherWorkspaceWithoutMembership() {
        Workspace anotherWorkspace = workspaceRepository.saveAndFlush(
                new Workspace("Other Workspace", "other-" + UUID.randomUUID())
        );

        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> authorizationService.requirePermission(
                        owner.getId(), anotherWorkspace.getId(), WORKSPACE_READ
                )
        );
    }

    @Test
    void shouldDenyInvitedMembership() {
        jdbcTemplate.update(
                "UPDATE workspace_memberships SET status = 'INVITED' WHERE id = ?",
                ownerMembership.getId()
        );

        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> authorizationService.requirePermission(
                        owner.getId(), workspace.getId(), WORKSPACE_READ
                )
        );
    }

    @Test
    void shouldDenySuspendedMembership() {
        ownerMembership.suspend();
        membershipRepository.saveAndFlush(ownerMembership);

        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> authorizationService.requirePermission(
                        owner.getId(), workspace.getId(), WORKSPACE_READ
                )
        );
    }

    @Test
    void shouldDenyRemovedMembership() {
        ownerMembership.remove();
        membershipRepository.saveAndFlush(ownerMembership);

        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> authorizationService.requirePermission(
                        owner.getId(), workspace.getId(), WORKSPACE_READ
                )
        );
    }

    @Test
    void shouldDenyAccessToSuspendedWorkspace() {
        workspace.suspend();
        workspaceRepository.saveAndFlush(workspace);

        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> authorizationService.requirePermission(
                        owner.getId(), workspace.getId(), WORKSPACE_READ
                )
        );
    }

    @Test
    void shouldDenyAccessToArchivedWorkspace() {
        jdbcTemplate.update(
                "UPDATE workspaces SET status = 'ARCHIVED' WHERE id = ?",
                workspace.getId()
        );

        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> authorizationService.requirePermission(
                        owner.getId(), workspace.getId(), WORKSPACE_READ
                )
        );
    }

    @Test
    void shouldDenyImmediatelyAfterPermissionIsRevoked() {
        Role ownerRole = roleRepository.findByCode("OWNER")
                .orElseThrow();

        UUID permissionId = jdbcTemplate.queryForObject(
                "SELECT id FROM permissions WHERE code = ?",
                UUID.class,
                WORKSPACE_READ
        );

        jdbcTemplate.update(
                "DELETE FROM role_permissions WHERE role_id = ? AND permission_id = ?",
                ownerRole.getId(),
                permissionId
        );

        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> authorizationService.requirePermission(
                        owner.getId(), workspace.getId(), WORKSPACE_READ
                )
        );
    }

    @Test
    void shouldDenyPendingVerificationUser() {
        UserAccount pendingUser = userAccountRepository.saveAndFlush(
                new UserAccount(
                        "pending-" + UUID.randomUUID() + "@example.test",
                        "Authorization Pending",
                        passwordEncoder.encode("Test-Password-123!")
                )
        );

        createMembership(pendingUser, workspace, "OWNER");

        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> authorizationService.requirePermission(
                        pendingUser.getId(), workspace.getId(), WORKSPACE_READ
                )
        );
    }

    @Test
    void shouldDenyDisabledUser() {
        owner.disable();
        userAccountRepository.saveAndFlush(owner);

        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> authorizationService.requirePermission(
                        owner.getId(), workspace.getId(), WORKSPACE_READ
                )
        );
    }

    @Test
    void shouldDenyLockedUser() {
        owner.lock();
        userAccountRepository.saveAndFlush(owner);

        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> authorizationService.requirePermission(
                        owner.getId(), workspace.getId(), WORKSPACE_READ
                )
        );
    }

    @Test
    void shouldDenyDeletedUser() {
        owner.markDeleted();
        userAccountRepository.saveAndFlush(owner);

        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> authorizationService.requirePermission(
                        owner.getId(), workspace.getId(), WORKSPACE_READ
                )
        );
    }

    @Test
    void shouldDenyUnknownPermission() {
        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> authorizationService.requirePermission(
                        owner.getId(), workspace.getId(), "workspace:unknown"
                )
        );
    }


    @Test
    void shouldListWorkspacesForOwnerAdminAndMember() {
        UserAccount admin = createActiveUser("list-admin");
        UserAccount member = createActiveUser("list-member");

        createMembership(admin, workspace, "ADMIN");
        createMembership(member, workspace, "MEMBER");

        assertEquals(
                List.of(workspace.getId()),
                workspaceQueryService.listAccessibleWorkspaces(owner.getId())
                        .stream().map(Workspace::getId).toList()
        );
        assertEquals(
                List.of(workspace.getId()),
                workspaceQueryService.listAccessibleWorkspaces(admin.getId())
                        .stream().map(Workspace::getId).toList()
        );
        assertEquals(
                List.of(workspace.getId()),
                workspaceQueryService.listAccessibleWorkspaces(member.getId())
                        .stream().map(Workspace::getId).toList()
        );
    }

    @Test
    void shouldOnlyListWorkspacesAccessibleToRequestedUser() {
        UserAccount anotherUser = createActiveUser("isolated-user");
        Workspace anotherWorkspace = workspaceRepository.saveAndFlush(
                new Workspace("Isolated Workspace", "isolated-" + UUID.randomUUID())
        );
        createMembership(anotherUser, anotherWorkspace, "MEMBER");

        assertEquals(
                List.of(workspace.getId()),
                workspaceQueryService.listAccessibleWorkspaces(owner.getId())
                        .stream().map(Workspace::getId).toList()
        );
        assertEquals(
                List.of(anotherWorkspace.getId()),
                workspaceQueryService.listAccessibleWorkspaces(anotherUser.getId())
                        .stream().map(Workspace::getId).toList()
        );
    }

    @Test
    void shouldExcludeInactiveUsersMembershipsAndWorkspaces() {
        UserAccount suspendedMembershipUser = createActiveUser("suspended-membership");
        Workspace suspendedMembershipWorkspace = workspaceRepository.saveAndFlush(
                new Workspace("Suspended Membership Workspace",
                        "suspended-membership-" + UUID.randomUUID())
        );
        WorkspaceMembership suspendedMembership = createMembership(
                suspendedMembershipUser, suspendedMembershipWorkspace, "MEMBER"
        );
        suspendedMembership.suspend();
        membershipRepository.saveAndFlush(suspendedMembership);

        assertTrue(workspaceQueryService
                .listAccessibleWorkspaces(suspendedMembershipUser.getId()).isEmpty());

        UserAccount suspendedWorkspaceUser = createActiveUser("suspended-workspace");
        Workspace suspendedWorkspace = workspaceRepository.saveAndFlush(
                new Workspace("Suspended Workspace", "suspended-workspace-" + UUID.randomUUID())
        );
        createMembership(suspendedWorkspaceUser, suspendedWorkspace, "MEMBER");
        suspendedWorkspace.suspend();
        workspaceRepository.saveAndFlush(suspendedWorkspace);

        assertTrue(workspaceQueryService
                .listAccessibleWorkspaces(suspendedWorkspaceUser.getId()).isEmpty());

        UserAccount disabledUser = createActiveUser("disabled-list-user");
        Workspace disabledUserWorkspace = workspaceRepository.saveAndFlush(
                new Workspace("Disabled User Workspace",
                        "disabled-user-" + UUID.randomUUID())
        );
        createMembership(disabledUser, disabledUserWorkspace, "MEMBER");
        disabledUser.disable();
        userAccountRepository.saveAndFlush(disabledUser);

        assertTrue(workspaceQueryService
                .listAccessibleWorkspaces(disabledUser.getId()).isEmpty());
    }

    @Test
    void shouldReturnWorkspaceOnlyOnceWhenMembershipHasMultipleReadableRoles() {
        Role adminRole = roleRepository.findByCode("ADMIN").orElseThrow();
        ownerMembership.assignRole(adminRole);
        membershipRepository.saveAndFlush(ownerMembership);

        List<Workspace> result =
                workspaceQueryService.listAccessibleWorkspaces(owner.getId());

        assertEquals(1, result.size());
        assertEquals(workspace.getId(), result.get(0).getId());
    }

    @Test
    void shouldReturnEmptyListWhenUserHasNoAccessibleWorkspace() {
        UserAccount userWithoutMembership = createActiveUser("no-workspace");

        assertTrue(workspaceQueryService
                .listAccessibleWorkspaces(userWithoutMembership.getId()).isEmpty());
    }

    @Test
    void shouldSortWorkspacesByCreatedAtThenId() {
        Workspace earlier = workspaceRepository.saveAndFlush(
                new Workspace("Earlier Workspace", "earlier-" + UUID.randomUUID())
        );
        Workspace tiedOne = workspaceRepository.saveAndFlush(
                new Workspace("Tied Workspace One", "tied-one-" + UUID.randomUUID())
        );
        Workspace tiedTwo = workspaceRepository.saveAndFlush(
                new Workspace("Tied Workspace Two", "tied-two-" + UUID.randomUUID())
        );
        Workspace later = workspaceRepository.saveAndFlush(
                new Workspace("Later Workspace", "later-" + UUID.randomUUID())
        );

        UserAccount sortingUser = createActiveUser("sorting");

        createMembership(sortingUser, earlier, "OWNER");
        createMembership(sortingUser, tiedOne, "OWNER");
        createMembership(sortingUser, tiedTwo, "OWNER");
        createMembership(sortingUser, later, "OWNER");

        jdbcTemplate.update(
                "UPDATE workspaces SET created_at = ? WHERE id = ?",
                Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")),
                earlier.getId()
        );
        Timestamp tiedTimestamp =
                Timestamp.from(Instant.parse("2026-01-02T00:00:00Z"));
        jdbcTemplate.update(
                "UPDATE workspaces SET created_at = ? WHERE id = ?",
                tiedTimestamp, tiedOne.getId()
        );
        jdbcTemplate.update(
                "UPDATE workspaces SET created_at = ? WHERE id = ?",
                tiedTimestamp, tiedTwo.getId()
        );
        jdbcTemplate.update(
                "UPDATE workspaces SET created_at = ? WHERE id = ?",
                Timestamp.from(Instant.parse("2026-01-03T00:00:00Z")),
                later.getId()
        );

        List<UUID> tiedIds = jdbcTemplate.query(
                """
                SELECT id
                FROM workspaces
                WHERE id IN (?, ?)
                ORDER BY id ASC
                """,
                (resultSet, rowNumber) ->
                        resultSet.getObject("id", UUID.class),
                tiedOne.getId(),
                tiedTwo.getId()
        );

        List<UUID> expectedIds = List.of(
                earlier.getId(),
                tiedIds.get(0),
                tiedIds.get(1),
                later.getId()
        );

        List<UUID> actualIds = workspaceQueryService
                .listAccessibleWorkspaces(sortingUser.getId())
                .stream()
                .map(Workspace::getId)
                .toList();

        assertEquals(expectedIds, actualIds);
    }

    @Test
    void shouldReportPermissionWithReadOnlyProbeForActiveOwner() {
        assertTrue(authorizationService.hasPermission(
                owner.getId(), workspace.getId(), WORKSPACE_READ
        ));
    }

    @Test
    void shouldReportNoPermissionWithReadOnlyProbeForSuspendedMembership() {
        ownerMembership.suspend();
        membershipRepository.saveAndFlush(ownerMembership);

        assertFalse(authorizationService.hasPermission(
                owner.getId(), workspace.getId(), WORKSPACE_READ
        ));
    }

    @Test
    void shouldReportNoPermissionWithReadOnlyProbeForSuspendedWorkspace() {
        workspace.suspend();
        workspaceRepository.saveAndFlush(workspace);

        assertFalse(authorizationService.hasPermission(
                owner.getId(), workspace.getId(), WORKSPACE_READ
        ));
    }

    @Test
    void shouldReportNoPermissionWithReadOnlyProbeForDisabledUser() {
        owner.disable();
        userAccountRepository.saveAndFlush(owner);

        assertFalse(authorizationService.hasPermission(
                owner.getId(), workspace.getId(), WORKSPACE_READ
        ));
    }

    @Test
    void shouldReportNoPermissionWithReadOnlyProbeForMissingPermission() {
        UserAccount member = createActiveUser("probe-member");
        createMembership(member, workspace, "MEMBER");

        assertTrue(authorizationService.hasPermission(
                member.getId(), workspace.getId(), WORKSPACE_READ
        ));
        assertFalse(authorizationService.hasPermission(
                member.getId(), workspace.getId(), WORKSPACE_DELETE
        ));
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
            UserAccount user,
            Workspace targetWorkspace,
            String roleCode
    ) {
        Role role = roleRepository.findByCode(roleCode)
                .orElseThrow();

        WorkspaceMembership membership =
                new WorkspaceMembership(targetWorkspace, user);

        membership.assignRole(role);

        return membershipRepository.saveAndFlush(membership);
    }
}
