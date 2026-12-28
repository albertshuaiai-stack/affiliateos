package com.affiliateos.backend.authorization;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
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

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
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
