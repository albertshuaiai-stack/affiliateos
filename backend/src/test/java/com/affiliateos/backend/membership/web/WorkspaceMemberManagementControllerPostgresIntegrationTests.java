package com.affiliateos.backend.membership.web;

import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.application.WorkspaceMemberInvitationService;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.platform.security.JwtTokenConstants;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;
import com.jayway.jsonpath.JsonPath;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@AutoConfigureMockMvc
@Testcontainers
class WorkspaceMemberManagementControllerPostgresIntegrationTests {

    private static final String TEST_JWT_KEY_ID = "affiliateos-local-2026";
    private static final String BASE_PATH =
            "/api/v1/workspaces/{workspaceId}/members/{userId}";
    private static final String LIST_PATH =
            "/api/v1/workspaces/{workspaceId}/members";
    private static final String CREATE_INVITATION_PATH =
            "/api/v1/workspaces/{workspaceId}/members/invitations";
    private static final String ACCEPT_INVITATION_PATH =
            "/api/v1/workspaces/{workspaceId}/members/invitations/accept";
    private static final String REVOKE_INVITATION_PATH =
            "/api/v1/workspaces/{workspaceId}/members/invitations/{invitationId}/revoke";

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

        TestJwtKeys keys = TestJwtKeysHolder.INSTANCE;
        registry.add(
                "affiliateos.security.jwt.private-key-path",
                () -> keys.privateKeyPath().toString()
        );
        registry.add(
                "affiliateos.security.jwt.public-key-path",
                () -> keys.publicKeyPath().toString()
        );
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private WorkspaceMemberInvitationService invitationService;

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

    @Test
    void shouldReturnClientErrorsForInvalidMemberCollectionPaths() throws Exception {
        Workspace workspace = createWorkspace("member-paths");
        UserAccount owner = createActiveUser("paths-owner");
        createMembership(owner, workspace, "OWNER");

        // GET on the POST-only invitations collection (used to fall into {userId} and 500)
        mockMvc.perform(get(LIST_PATH + "/invitations", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));

        // non-UUID member path: no handler -> 404 ProblemDetail (never 500)
        mockMvc.perform(get(LIST_PATH + "/not-a-uuid", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        // D3 documented exception: GET /members/{userId} answers 403 WORKSPACE_ACCESS_DENIED for
        // unknown/foreign member ids (anti-enumeration), never 500.
        mockMvc.perform(get(BASE_PATH, workspace.getId(), UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
    }

    @Test
    void shouldSuspendReactivateMemberAndAudit() throws Exception {
        Workspace workspace = createWorkspace("suspend-http");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount target = createActiveUser("target");
        createMembership(target, workspace, "MEMBER");

        mockMvc.perform(post(BASE_PATH + "/suspend", workspace.getId(), target.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("SUSPENDED"));

        assertEquals("SUSPENDED", membershipStatus(workspace.getId(), target.getId()));
        assertEquals(1, auditCount(workspace.getId(), "WORKSPACE_MEMBER_SUSPENDED"));

        mockMvc.perform(post(BASE_PATH + "/reactivate", workspace.getId(), target.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        assertEquals("ACTIVE", membershipStatus(workspace.getId(), target.getId()));
        assertEquals(1, auditCount(workspace.getId(), "WORKSPACE_MEMBER_REACTIVATED"));
    }

    @Test
    void shouldUpdateRolesAndReturnUpdatedMembership() throws Exception {
        Workspace workspace = createWorkspace("roles-http");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount target = createActiveUser("target");
        WorkspaceMembership targetMembership =
                createMembership(target, workspace, "MEMBER");

        mockMvc.perform(put(BASE_PATH + "/roles", workspace.getId(), target.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleCodes\":[\"ADMIN\",\"MEMBER\"]}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.roles.length()").value(2))
                .andExpect(jsonPath("$.roles[0].code").value("ADMIN"))
                .andExpect(jsonPath("$.roles[1].code").value("MEMBER"));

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
    }

    @Test
    void shouldRemoveMemberAndLetMemberSelfLeave() throws Exception {
        Workspace workspace = createWorkspace("remove-http");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount member = createActiveUser("removed-member");
        createMembership(member, workspace, "MEMBER");
        UserAccount leaver = createActiveUser("leaver");
        createMembership(leaver, workspace, "MEMBER");

        mockMvc.perform(post(BASE_PATH + "/remove", workspace.getId(), member.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REMOVED"));

        mockMvc.perform(post(BASE_PATH + "/remove", workspace.getId(), leaver.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(leaver)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REMOVED"));

        assertEquals("REMOVED", membershipStatus(workspace.getId(), member.getId()));
        assertEquals("REMOVED", membershipStatus(workspace.getId(), leaver.getId()));
        assertEquals(1, auditCount(workspace.getId(), "WORKSPACE_MEMBER_REMOVED"));
        assertEquals(1, auditCount(workspace.getId(), "WORKSPACE_MEMBER_LEFT"));
    }

    @Test
    void shouldRejectAdminManagingOwner() throws Exception {
        Workspace workspace = createWorkspace("admin-owner-http");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount admin = createActiveUser("admin");
        createMembership(admin, workspace, "ADMIN");

        mockMvc.perform(post(BASE_PATH + "/suspend", workspace.getId(), owner.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));

        assertEquals("ACTIVE", membershipStatus(workspace.getId(), owner.getId()));
        assertEquals(0, auditCount(workspace.getId(), "WORKSPACE_MEMBER_SUSPENDED"));
    }

    @Test
    void shouldReturnNotFoundForUnknownTarget() throws Exception {
        Workspace workspace = createWorkspace("unknown-target");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount unknown = createActiveUser("unknown");

        mockMvc.perform(post(BASE_PATH + "/suspend", workspace.getId(), unknown.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MEMBER_NOT_FOUND"));

        assertEquals(0, auditCount(workspace.getId(), "WORKSPACE_MEMBER_SUSPENDED"));
    }

    @Test
    void shouldRejectInvalidRoleRequests() throws Exception {
        Workspace workspace = createWorkspace("invalid-roles");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount target = createActiveUser("target");
        createMembership(target, workspace, "MEMBER");

        mockMvc.perform(put(BASE_PATH + "/roles", workspace.getId(), target.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleCodes\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(put(BASE_PATH + "/roles", workspace.getId(), target.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleCodes\":[\"UNKNOWN\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        assertEquals(Set.of("MEMBER"), roleCodesOf(workspace.getId(), target.getId()));
        assertEquals(0, auditCount(workspace.getId(), "WORKSPACE_MEMBER_ROLES_UPDATED"));
    }

    @Test
    void shouldRejectLastOwnerSelfDemotion() throws Exception {
        Workspace workspace = createWorkspace("last-owner-http");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");

        mockMvc.perform(put(BASE_PATH + "/roles", workspace.getId(), owner.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleCodes\":[\"MEMBER\"]}"))
                .andExpect(status().isConflict())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("LAST_OWNER_PROTECTION"));

        assertEquals(Set.of("OWNER"), roleCodesOf(workspace.getId(), owner.getId()));
        assertEquals("ACTIVE", membershipStatus(workspace.getId(), owner.getId()));
        assertEquals(0, auditCount(workspace.getId(), "WORKSPACE_MEMBER_ROLES_UPDATED"));
    }

    @Test
    void shouldMaskEmailsForNonManagersInListAndDetail() throws Exception {
        Workspace workspace = createWorkspace("masking-http");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount viewer = createActiveUser("viewer");
        createMembership(viewer, workspace, "MEMBER");
        UserAccount target = createActiveUser("target");
        createMembership(target, workspace, "MEMBER");

        String body = mockMvc.perform(get(LIST_PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(viewer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(3))
                .andReturn().getResponse().getContentAsString();

        assertEquals(List.of(viewer.getEmail()), emailsOf(body, viewer.getId()));
        assertEquals(List.of(maskedEmail(owner)), emailsOf(body, owner.getId()));
        assertEquals(List.of(maskedEmail(target)), emailsOf(body, target.getId()));

        mockMvc.perform(get(BASE_PATH, workspace.getId(), viewer.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(viewer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(viewer.getEmail()));

        mockMvc.perform(get(BASE_PATH, workspace.getId(), target.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(viewer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(maskedEmail(target)));

        String ownerBody = mockMvc.perform(get(LIST_PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertEquals(List.of(target.getEmail()), emailsOf(ownerBody, target.getId()));
    }

    @Test
    void shouldExcludeRemovedMembersUnlessManagersRequestThem() throws Exception {
        Workspace workspace = createWorkspace("removed-list-http");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount viewer = createActiveUser("viewer");
        createMembership(viewer, workspace, "MEMBER");
        UserAccount removed = createActiveUser("removed");
        createMembership(removed, workspace, "MEMBER");

        mockMvc.perform(post(BASE_PATH + "/remove", workspace.getId(), removed.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk());

        mockMvc.perform(get(LIST_PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(viewer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2));

        mockMvc.perform(get(LIST_PATH, workspace.getId())
                        .param("includeRemoved", "true")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(viewer)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));

        mockMvc.perform(get(LIST_PATH, workspace.getId())
                        .param("includeRemoved", "true")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(3));

        mockMvc.perform(get(BASE_PATH, workspace.getId(), removed.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MEMBER_NOT_FOUND"));
    }

    @Test
    void shouldExposeInvitationIdAndSupportRevokeAndReinvite() throws Exception {
        Workspace workspace = createWorkspace("revoke-http");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount invited = createActiveUser("invited");

        String createBody = mockMvc.perform(post(CREATE_INVITATION_PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + invited.getEmail() + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.invitationId").isString())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();

        UUID invitationId = UUID.fromString(JsonPath.read(createBody, "$.invitationId"));
        String firstToken = JsonPath.read(createBody, "$.token");

        assertEquals("PENDING", stringQuery(
                "SELECT status FROM workspace_member_invitations WHERE id = ?", invitationId));
        assertEquals("INVITED", membershipStatus(workspace.getId(), invited.getId()));
        assertEquals(Set.of(), roleCodesOf(workspace.getId(), invited.getId()));

        mockMvc.perform(post(REVOKE_INVITATION_PATH, workspace.getId(), invitationId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Cache-Control", "no-store"));

        assertEquals("REVOKED", stringQuery(
                "SELECT status FROM workspace_member_invitations WHERE id = ?", invitationId));
        assertEquals("INVITED", membershipStatus(workspace.getId(), invited.getId()));

        mockMvc.perform(post(ACCEPT_INVITATION_PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(invited))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + firstToken + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_WORKSPACE_INVITATION"));

        mockMvc.perform(post(REVOKE_INVITATION_PATH, workspace.getId(), invitationId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVITATION_NOT_PENDING"));

        String reCreateBody = mockMvc.perform(post(CREATE_INVITATION_PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + invited.getEmail() + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        String secondToken = JsonPath.read(reCreateBody, "$.token");
        assertNotEquals(firstToken, secondToken);

        mockMvc.perform(post(ACCEPT_INVITATION_PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(invited))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + secondToken + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        assertEquals("ACCEPTED", stringQuery(
                "SELECT status FROM workspace_member_invitations WHERE id = ?",
                UUID.fromString(JsonPath.read(reCreateBody, "$.invitationId"))));
        assertEquals(Set.of("MEMBER"), roleCodesOf(workspace.getId(), invited.getId()));
    }

    @Test
    void shouldReturnNotFoundWhenRevokingInvitationFromAnotherWorkspace() throws Exception {
        Workspace workspace = createWorkspace("revoke-owner-ws");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount invited = createActiveUser("invited");

        UUID invitationId = invitationService.createInvitation(
                workspace.getId(),
                invited.getEmail(),
                owner.getId()
        ).invitationId();

        Workspace otherWorkspace = createWorkspace("revoke-other-ws");
        UserAccount otherOwner = createActiveUser("other-owner");
        createMembership(otherOwner, otherWorkspace, "OWNER");

        mockMvc.perform(post(REVOKE_INVITATION_PATH, otherWorkspace.getId(), invitationId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(otherOwner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("INVITATION_NOT_FOUND"));

        assertEquals("PENDING", stringQuery(
                "SELECT status FROM workspace_member_invitations WHERE id = ?", invitationId));
    }

    @Test
    void shouldRejectAdminGrantingAdminRole() throws Exception {
        Workspace workspace = createWorkspace("admin-grant-admin-http");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount admin = createActiveUser("admin");
        createMembership(admin, workspace, "ADMIN");
        UserAccount member = createActiveUser("member");
        createMembership(member, workspace, "MEMBER");

        mockMvc.perform(put(BASE_PATH + "/roles", workspace.getId(), member.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleCodes\":[\"ADMIN\",\"MEMBER\"]}"))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));

        assertEquals(Set.of("MEMBER"), roleCodesOf(workspace.getId(), member.getId()));
        assertEquals(0, auditCount(workspace.getId(), "WORKSPACE_MEMBER_ROLES_UPDATED"));
    }

    @Test
    void shouldRejectAdminManagingPrivilegedTargets() throws Exception {
        Workspace workspace = createWorkspace("admin-privileged-http");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount admin = createActiveUser("admin");
        createMembership(admin, workspace, "ADMIN");
        UserAccount otherAdmin = createActiveUser("other-admin");
        createMembership(otherAdmin, workspace, "ADMIN");

        mockMvc.perform(post(BASE_PATH + "/remove", workspace.getId(), owner.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(post(BASE_PATH + "/remove", workspace.getId(), otherAdmin.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(put(BASE_PATH + "/roles", workspace.getId(), owner.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleCodes\":[\"MEMBER\"]}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(put(BASE_PATH + "/roles", workspace.getId(), otherAdmin.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleCodes\":[\"MEMBER\"]}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));

        assertEquals("ACTIVE", membershipStatus(workspace.getId(), owner.getId()));
        assertEquals("ACTIVE", membershipStatus(workspace.getId(), otherAdmin.getId()));
        assertEquals(Set.of("OWNER"), roleCodesOf(workspace.getId(), owner.getId()));
        assertEquals(Set.of("ADMIN"), roleCodesOf(workspace.getId(), otherAdmin.getId()));
        assertEquals(0, auditCount(workspace.getId(), "WORKSPACE_MEMBER_REMOVED"));
        assertEquals(0, auditCount(workspace.getId(), "WORKSPACE_MEMBER_ROLES_UPDATED"));
    }

    @Test
    void shouldKeepInvitedAndSuspendedMembersInDefaultList() throws Exception {
        Workspace workspace = createWorkspace("list-policy-http");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount viewer = createActiveUser("viewer");
        createMembership(viewer, workspace, "MEMBER");
        UserAccount suspended = createActiveUser("suspended");
        createMembership(suspended, workspace, "MEMBER");
        UserAccount invited = createActiveUser("invited");
        UserAccount removed = createActiveUser("removed");
        createMembership(removed, workspace, "MEMBER");

        mockMvc.perform(post(BASE_PATH + "/suspend", workspace.getId(), suspended.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk());
        invitationService.createInvitation(
                workspace.getId(), invited.getEmail(), owner.getId());
        mockMvc.perform(post(BASE_PATH + "/remove", workspace.getId(), removed.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk());

        String defaultBody = mockMvc.perform(get(LIST_PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(viewer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(4))
                .andReturn().getResponse().getContentAsString();

        assertEquals(List.of("SUSPENDED"), statusesOf(defaultBody, suspended.getId()));
        assertEquals(List.of("INVITED"), statusesOf(defaultBody, invited.getId()));
        assertTrue(statusesOf(defaultBody, removed.getId()).isEmpty());

        mockMvc.perform(get(LIST_PATH, workspace.getId())
                        .param("includeRemoved", "true")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(5));
    }

    @Test
    void shouldRejectRevocationWithoutMembersInvitePermission() throws Exception {
        Workspace workspace = createWorkspace("revoke-permission-http");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount member = createActiveUser("member");
        createMembership(member, workspace, "MEMBER");
        UserAccount invited = createActiveUser("invited");

        UUID invitationId = invitationService.createInvitation(
                workspace.getId(),
                invited.getEmail(),
                owner.getId()
        ).invitationId();

        mockMvc.perform(post(REVOKE_INVITATION_PATH, workspace.getId(), invitationId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));

        assertEquals("PENDING", stringQuery(
                "SELECT status FROM workspace_member_invitations WHERE id = ?", invitationId));
        assertEquals(0, auditCount(workspace.getId(), "WORKSPACE_MEMBER_INVITATION_REVOKED"));
    }

    @Test
    void shouldRejectRevokingAcceptedInvitation() throws Exception {
        Workspace workspace = createWorkspace("revoke-accepted-http");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount invited = createActiveUser("invited");

        String createBody = mockMvc.perform(post(CREATE_INVITATION_PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + invited.getEmail() + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        UUID invitationId = UUID.fromString(JsonPath.read(createBody, "$.invitationId"));
        String token = JsonPath.read(createBody, "$.token");

        mockMvc.perform(post(ACCEPT_INVITATION_PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(invited))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + token + "\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post(REVOKE_INVITATION_PATH, workspace.getId(), invitationId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVITATION_NOT_PENDING"));

        assertEquals("ACCEPTED", stringQuery(
                "SELECT status FROM workspace_member_invitations WHERE id = ?", invitationId));
        assertEquals(0, auditCount(workspace.getId(), "WORKSPACE_MEMBER_INVITATION_REVOKED"));
        assertEquals(1, auditCount(workspace.getId(), "WORKSPACE_MEMBER_INVITATION_ACCEPTED"));
    }

    @Test
    void shouldDeduplicateRoleCodesAndRejectInvalidRolePayloads() throws Exception {
        Workspace workspace = createWorkspace("roles-edges-http");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount target = createActiveUser("target");
        createMembership(target, workspace, "MEMBER");

        mockMvc.perform(put(BASE_PATH + "/roles", workspace.getId(), target.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleCodes\":[\"MEMBER\",\"MEMBER\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles.length()").value(1))
                .andExpect(jsonPath("$.roles[0].code").value("MEMBER"));

        assertEquals(Set.of("MEMBER"), roleCodesOf(workspace.getId(), target.getId()));
        assertEquals(0, auditCount(workspace.getId(), "WORKSPACE_MEMBER_ROLES_UPDATED"));

        mockMvc.perform(put(BASE_PATH + "/roles", workspace.getId(), target.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleCodes\":null}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(put(BASE_PATH + "/roles", workspace.getId(), target.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleCodes\":[\"MEMBER\",null]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        assertEquals(Set.of("MEMBER"), roleCodesOf(workspace.getId(), target.getId()));
        assertEquals(0, auditCount(workspace.getId(), "WORKSPACE_MEMBER_ROLES_UPDATED"));
    }

    @Test
    void shouldRejectRoleUpdateOnSuspendedMember() throws Exception {
        Workspace workspace = createWorkspace("roles-suspended-http");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount target = createActiveUser("target");
        createMembership(target, workspace, "MEMBER");

        mockMvc.perform(post(BASE_PATH + "/suspend", workspace.getId(), target.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk());

        mockMvc.perform(put(BASE_PATH + "/roles", workspace.getId(), target.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleCodes\":[\"ADMIN\",\"MEMBER\"]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_MEMBERSHIP_STATE"));

        assertEquals(Set.of("MEMBER"), roleCodesOf(workspace.getId(), target.getId()));
        assertEquals(0, auditCount(workspace.getId(), "WORKSPACE_MEMBER_ROLES_UPDATED"));
    }

    @SuppressWarnings("unchecked")
    private List<String> statusesOf(String body, UUID userId) {
        return (List<String>) JsonPath.read(
                body,
                "$.content[?(@.userId == '" + userId + "')].status"
        );
    }

    @SuppressWarnings("unchecked")
    private List<String> emailsOf(String body, UUID userId) {
        return (List<String>) JsonPath.read(
                body,
                "$.content[?(@.userId == '" + userId + "')].email"
        );
    }

    private String maskedEmail(UserAccount user) {
        String email = user.getEmail();
        int atIndex = email.indexOf('@');
        return email.charAt(0) + "***" + email.substring(atIndex);
    }

    private String bearerToken(UserAccount user) {
        Instant now = Instant.now();

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(JwtTokenConstants.ISSUER)
                .subject(user.getId().toString())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .id(UUID.randomUUID().toString())
                .audience(List.of(JwtTokenConstants.AUDIENCE))
                .claim("token_type", JwtTokenConstants.ACCESS_TOKEN_TYPE)
                .claim("email", user.getEmail())
                .build();

        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256)
                .type("JWT")
                .keyId(TEST_JWT_KEY_ID)
                .build();

        String token = jwtEncoder.encode(
                JwtEncoderParameters.from(header, claims)
        ).getTokenValue();

        return "Bearer " + token;
    }

    private Workspace createWorkspace(String prefix) {
        return workspaceRepository.saveAndFlush(
                new Workspace(
                        "HTTP " + prefix,
                        prefix + "-" + UUID.randomUUID()
                )
        );
    }

    private UserAccount createActiveUser(String prefix) {
        UserAccount user = new UserAccount(
                prefix + "-" + UUID.randomUUID() + "@example.test",
                "HTTP " + prefix,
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

    private String membershipStatus(UUID workspaceId, UUID userId) {
        return stringQuery(
                "SELECT status FROM workspace_memberships WHERE workspace_id = ? AND user_id = ?",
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

    private String stringQuery(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, String.class, args);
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

    @AfterAll
    static void deleteTemporaryJwtKeys() throws IOException {
        TestJwtKeysHolder.INSTANCE.delete();
    }

    private record TestJwtKeys(
            Path privateKeyPath,
            Path publicKeyPath
    ) {
        private static TestJwtKeys create() {
            try {
                KeyPairGenerator generator =
                        KeyPairGenerator.getInstance("RSA");
                generator.initialize(2048);

                KeyPair keyPair = generator.generateKeyPair();

                Path directory = Files.createTempDirectory(
                        "affiliateos-member-management-http-jwt-"
                );

                Path privatePath = directory.resolve("jwt-private.pem");
                Path publicPath = directory.resolve("jwt-public.pem");

                writePem(
                        privatePath,
                        "PRIVATE KEY",
                        ((RSAPrivateKey) keyPair.getPrivate()).getEncoded()
                );

                writePem(
                        publicPath,
                        "PUBLIC KEY",
                        ((RSAPublicKey) keyPair.getPublic()).getEncoded()
                );

                return new TestJwtKeys(privatePath, publicPath);
            } catch (GeneralSecurityException | IOException exception) {
                throw new IllegalStateException(
                        "Unable to prepare integration-test JWT keys.",
                        exception
                );
            }
        }

        private static void writePem(
                Path path,
                String type,
                byte[] encodedKey
        ) throws IOException {
            String pem = "-----BEGIN " + type + "-----\n"
                    + Base64.getMimeEncoder(64, new byte[]{'\n'})
                            .encodeToString(encodedKey)
                    + "\n-----END " + type + "-----\n";

            Files.writeString(path, pem);
        }

        private void delete() throws IOException {
            Files.deleteIfExists(privateKeyPath);
            Files.deleteIfExists(publicKeyPath);

            Path directory = privateKeyPath.getParent();
            if (directory != null) {
                Files.deleteIfExists(directory);
            }
        }
    }

    private static final class TestJwtKeysHolder {
        private static final TestJwtKeys INSTANCE = TestJwtKeys.create();
    }
}
