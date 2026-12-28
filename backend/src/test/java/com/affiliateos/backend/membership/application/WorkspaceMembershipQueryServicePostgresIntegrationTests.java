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
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Testcontainers
@Transactional
class WorkspaceMembershipQueryServicePostgresIntegrationTests {

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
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
    private WorkspaceMembershipQueryService queryService;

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

    @Test
    void shouldReturnPagedMembersAndMapRoleDetails() {
        Workspace workspace = createWorkspace("query-page");
        UserAccount owner = createActiveUser("query-owner");
        UserAccount member = createActiveUser("query-member");

        createMembership(owner, workspace, "OWNER");
        createMembership(member, workspace, "MEMBER");

        Page<WorkspaceMembershipResponse> result = queryService.listMembers(
                owner.getId(),
                workspace.getId(),
                PageRequest.of(
                        0,
                        10,
                        Sort.by("createdAt").ascending().and(Sort.by("id").ascending())
                ),
                false
        );

        assertEquals(2, result.getTotalElements());
        assertEquals(1, result.getTotalPages());

        WorkspaceMembershipResponse memberResponse = result.getContent().stream()
                .filter(item -> item.userId().equals(member.getId()))
                .findFirst()
                .orElseThrow();

        assertEquals(member.getEmail(), memberResponse.email());
        assertEquals(member.getDisplayName(), memberResponse.displayName());
        assertEquals("ACTIVE", memberResponse.status());
        assertEquals(1, memberResponse.roles().size());
        assertEquals("MEMBER", memberResponse.roles().getFirst().code());
        assertNotNull(memberResponse.roles().getFirst().name());
        assertNotNull(memberResponse.membershipId());
        assertNotNull(memberResponse.createdAt());
    }

    @Test
    void shouldRejectRequesterWithoutWorkspaceMembership() {
        Workspace workspace = createWorkspace("query-denied");
        UserAccount requester = createActiveUser("query-outsider");

        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> queryService.listMembers(
                        requester.getId(),
                        workspace.getId(),
                        PageRequest.of(0, 20),
                        false
                )
        );
    }

    @Test
    void shouldReturnMemberDetailsWithinWorkspace() {
        Workspace workspace = createWorkspace("query-detail");
        UserAccount owner = createActiveUser("detail-owner");
        UserAccount member = createActiveUser("detail-member");

        createMembership(owner, workspace, "OWNER");
        createMembership(member, workspace, "MEMBER");

        WorkspaceMembershipResponse result = queryService.getMember(
                owner.getId(),
                workspace.getId(),
                member.getId()
        );

        assertEquals(member.getId(), result.userId());
        assertEquals(member.getEmail(), result.email());
        assertEquals("ACTIVE", result.status());
        assertEquals("MEMBER", result.roles().getFirst().code());
    }

    @Test
    void shouldNotReturnMemberFromAnotherWorkspace() {
        Workspace requesterWorkspace = createWorkspace("query-source");
        Workspace otherWorkspace = createWorkspace("query-other");

        UserAccount owner = createActiveUser("isolation-owner");
        UserAccount otherMember = createActiveUser("isolation-member");

        createMembership(owner, requesterWorkspace, "OWNER");
        createMembership(otherMember, otherWorkspace, "MEMBER");

        assertThrows(
                WorkspaceAccessDeniedException.class,
                () -> queryService.getMember(
                        owner.getId(),
                        requesterWorkspace.getId(),
                        otherMember.getId()
                )
        );
    }

    private Workspace createWorkspace(String prefix) {
        return workspaceRepository.saveAndFlush(
                new Workspace(
                        "Query " + prefix,
                        prefix + "-" + UUID.randomUUID()
                )
        );
    }

    private UserAccount createActiveUser(String prefix) {
        UserAccount user = new UserAccount(
                prefix + "-" + UUID.randomUUID() + "@example.test",
                "Query " + prefix,
                passwordEncoder.encode("Test-Password-123!")
        );
        user.markEmailVerified();
        return userAccountRepository.saveAndFlush(user);
    }

    private WorkspaceMembership createMembership(
            UserAccount user,
            Workspace workspace,
            String roleCode
    ) {
        Role role = roleRepository.findByCode(roleCode).orElseThrow();
        WorkspaceMembership membership = new WorkspaceMembership(workspace, user);
        membership.assignRole(role);
        return membershipRepository.saveAndFlush(membership);
    }
}
