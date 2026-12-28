package com.affiliateos.backend.membership.infrastructure;

import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@Testcontainers
@Transactional
class WorkspaceMembershipRepositoryPostgresIntegrationTests {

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
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private WorkspaceMembershipRepository membershipRepository;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private Workspace workspace;

    @BeforeEach
    void setUp() {
        workspace = workspaceRepository.saveAndFlush(
                new Workspace("Membership Repository Test", "membership-" + UUID.randomUUID())
        );
    }

    @Test
    void shouldFindWorkspaceWithPessimisticWriteQuery() {
        Workspace lockedWorkspace = workspaceRepository
                .findByIdForUpdate(workspace.getId())
                .orElseThrow();

        assertEquals(workspace.getId(), lockedWorkspace.getId());
    }

    @Test
    void shouldFindWorkspaceMembershipWithPessimisticWriteQuery() {
        WorkspaceMembership membership =
                createMembership("locked-member", "MEMBER", workspace);

        WorkspaceMembership lockedMembership = membershipRepository
                .findByWorkspaceAndUserForUpdate(
                        workspace.getId(),
                        membership.getUser().getId()
                )
                .orElseThrow();

        assertEquals(membership.getId(), lockedMembership.getId());
        assertEquals(workspace.getId(), lockedMembership.getWorkspace().getId());
    }

    @Test
    void shouldReturnEmptyWhenWorkspaceMembershipDoesNotExistForUpdate() {
        assertFalse(membershipRepository.findByWorkspaceAndUserForUpdate(
                workspace.getId(),
                UUID.randomUUID()
        ).isPresent());
    }

    @Test
    void shouldReturnWorkspaceMembershipsAsSeparatePages() {
        createMembership("member-one", "MEMBER", workspace);
        createMembership("member-two", "MEMBER", workspace);
        createMembership("member-three", "MEMBER", workspace);

        Workspace anotherWorkspace = workspaceRepository.saveAndFlush(
                new Workspace("Another Workspace", "another-" + UUID.randomUUID())
        );
        createMembership("other-member", "MEMBER", anotherWorkspace);

        PageRequest firstPageRequest = PageRequest.of(
                0, 2, Sort.by(Sort.Direction.ASC, "createdAt")
        );
        PageRequest secondPageRequest = PageRequest.of(
                1, 2, Sort.by(Sort.Direction.ASC, "createdAt")
        );

        Page<WorkspaceMembership> firstPage =
                membershipRepository.findAllByWorkspace_Id(
                        workspace.getId(), firstPageRequest
                );
        Page<WorkspaceMembership> secondPage =
                membershipRepository.findAllByWorkspace_Id(
                        workspace.getId(), secondPageRequest
                );

        assertEquals(3, firstPage.getTotalElements());
        assertEquals(2, firstPage.getContent().size());
        assertEquals(2, firstPage.getTotalPages());
        assertEquals(1, secondPage.getContent().size());
        assertEquals(3, secondPage.getTotalElements());

        assertTrue(firstPage.getContent().stream()
                .allMatch(m -> m.getWorkspace().getId().equals(workspace.getId())));
        assertTrue(secondPage.getContent().stream()
                .allMatch(m -> m.getWorkspace().getId().equals(workspace.getId())));
    }

    @Test
    void shouldCountOnlyActiveMembershipsWithOwnerRole() {
        WorkspaceMembership firstOwner =
                createMembership("owner-one", "OWNER", workspace);
        createMembership("owner-two", "OWNER", workspace);
        createMembership("admin-one", "ADMIN", workspace);

        assertEquals(2, membershipRepository.countActiveOwnersByWorkspaceId(
                workspace.getId()
        ));

        firstOwner.suspend();
        membershipRepository.flush();

        assertEquals(1, membershipRepository.countActiveOwnersByWorkspaceId(
                workspace.getId()
        ));

        firstOwner.reactivate();
        membershipRepository.flush();

        assertEquals(2, membershipRepository.countActiveOwnersByWorkspaceId(
                workspace.getId()
        ));

        firstOwner.remove();
        membershipRepository.flush();

        assertEquals(1, membershipRepository.countActiveOwnersByWorkspaceId(
                workspace.getId()
        ));
    }

    private WorkspaceMembership createMembership(
            String prefix,
            String roleCode,
            Workspace targetWorkspace
    ) {
        UserAccount user = new UserAccount(
                prefix + "-" + UUID.randomUUID() + "@example.test",
                "Repository Test " + prefix,
                passwordEncoder.encode("Test-Password-123!")
        );
        user.markEmailVerified();
        user = userAccountRepository.saveAndFlush(user);

        Role role = roleRepository.findByCode(roleCode).orElseThrow();

        WorkspaceMembership membership =
                new WorkspaceMembership(targetWorkspace, user);
        membership.assignRole(role);

        return membershipRepository.saveAndFlush(membership);
    }
}
