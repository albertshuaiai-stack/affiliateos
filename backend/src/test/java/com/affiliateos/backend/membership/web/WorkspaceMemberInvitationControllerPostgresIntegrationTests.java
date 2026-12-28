package com.affiliateos.backend.membership.web;

import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.application.InvitationTokenGenerator;
import com.affiliateos.backend.membership.application.WorkspaceMemberInvitationAcceptanceService;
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
import org.springframework.test.web.servlet.ResultActions;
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
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@AutoConfigureMockMvc
@Testcontainers
class WorkspaceMemberInvitationControllerPostgresIntegrationTests {

    private static final String TEST_JWT_KEY_ID = "affiliateos-local-2026";

    private static final String CREATE_PATH =
            "/api/v1/workspaces/{workspaceId}/members/invitations";
    private static final String ACCEPT_PATH =
            "/api/v1/workspaces/{workspaceId}/members/invitations/accept";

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
    private WorkspaceMemberInvitationAcceptanceService acceptanceService;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private WorkspaceMembershipRepository membershipRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private InvitationTokenGenerator invitationTokenGenerator;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void shouldCreateInvitationAndPersistInvitedMembership() throws Exception {
        Workspace workspace = createWorkspace("http-create");
        UserAccount owner = createActiveUser("http-owner");
        UserAccount invited = createActiveUser("http-invited");
        createMembership(owner, workspace, "OWNER");

        String body = mockMvc.perform(post(CREATE_PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + invited.getEmail() + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.token").isString())
                .andExpect(jsonPath("$.expiresAt").exists())
                .andReturn()
                .getResponse()
                .getContentAsString();

        String rawToken = JsonPath.read(body, "$.token");

        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM workspace_member_invitations
                WHERE workspace_id = ?
                  AND invited_user_id = ?
                  AND status = 'PENDING'
                  AND token_hash = ?
                """,
                workspace.getId(),
                invited.getId(),
                invitationTokenGenerator.hashToken(rawToken)
        ));
        assertEquals("INVITED", stringQuery(
                """
                SELECT status
                FROM workspace_memberships
                WHERE workspace_id = ? AND user_id = ?
                """,
                workspace.getId(),
                invited.getId()
        ));
        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM audit_logs
                WHERE workspace_id = ? AND action = 'WORKSPACE_MEMBER_INVITED'
                """,
                workspace.getId()
        ));
    }

    @Test
    void shouldReturnConflictWhenUsableInvitationAlreadyPending() throws Exception {
        Workspace workspace = createWorkspace("http-conflict");
        UserAccount owner = createActiveUser("http-conflict-owner");
        UserAccount invited = createActiveUser("http-conflict-invited");
        createMembership(owner, workspace, "OWNER");
        invitationService.createInvitation(
                workspace.getId(),
                invited.getEmail(),
                owner.getId()
        );

        mockMvc.perform(post(CREATE_PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + invited.getEmail() + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("INVITATION_ALREADY_PENDING"))
                .andExpect(jsonPath("$.title").value("Invitation already pending"))
                .andExpect(jsonPath("$.detail")
                        .value("An invitation for this user is already pending."));

        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM workspace_member_invitations
                WHERE workspace_id = ? AND invited_user_id = ?
                """,
                workspace.getId(),
                invited.getId()
        ));
        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM audit_logs
                WHERE workspace_id = ? AND action = 'WORKSPACE_MEMBER_INVITED'
                """,
                workspace.getId()
        ));
    }

    @Test
    void shouldReturnSameGenericBadRequestForUnknownAndInactiveInvitees()
            throws Exception {
        Workspace workspace = createWorkspace("http-hidden");
        UserAccount owner = createActiveUser("http-hidden-owner");
        UserAccount pendingInvitee = createPendingUser("http-pending-invitee");
        createMembership(owner, workspace, "OWNER");
        String unknownEmail = "unknown-" + UUID.randomUUID() + "@example.test";

        String unknownBody = mockMvc.perform(post(CREATE_PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + unknownEmail + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("INVITATION_NOT_AVAILABLE"))
                .andExpect(jsonPath("$.title").value("Invitation cannot be created"))
                .andExpect(jsonPath("$.detail")
                        .value("The invitation request cannot be completed."))
                .andReturn()
                .getResponse()
                .getContentAsString();

        String pendingBody = mockMvc.perform(post(CREATE_PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + pendingInvitee.getEmail() + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVITATION_NOT_AVAILABLE"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertEquals(
                unknownBody,
                pendingBody,
                "Unknown and inactive invitees must produce the same generic body"
        );
        assertFalse(unknownBody.contains(unknownEmail));
        assertFalse(unknownBody.contains("INVITED_USER_NOT_FOUND"));
        assertFalse(unknownBody.contains("USER_UNAVAILABLE"));
        assertEquals(0, count(
                """
                SELECT COUNT(*)
                FROM workspace_member_invitations
                WHERE workspace_id = ?
                """,
                workspace.getId()
        ));
        assertEquals(0, count(
                """
                SELECT COUNT(*)
                FROM workspace_memberships
                WHERE workspace_id = ? AND user_id = ?
                """,
                workspace.getId(),
                pendingInvitee.getId()
        ));
    }

    @Test
    void shouldReturnForbiddenWhenRequesterLacksInvitePermission() throws Exception {
        Workspace workspace = createWorkspace("http-forbidden");
        UserAccount member = createActiveUser("http-member-only");
        UserAccount invited = createActiveUser("http-forbidden-invitee");
        createMembership(member, workspace, "MEMBER");

        mockMvc.perform(post(CREATE_PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + invited.getEmail() + "\"}"))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));

        assertEquals(0, count(
                """
                SELECT COUNT(*)
                FROM workspace_member_invitations
                WHERE workspace_id = ?
                """,
                workspace.getId()
        ));
    }

    @Test
    void shouldAcceptInvitationOverHttpAndReturnActiveMembership() throws Exception {
        Workspace workspace = createWorkspace("http-accept");
        UserAccount owner = createActiveUser("http-accept-owner");
        UserAccount invited = createActiveUser("http-accept-invited");
        createMembership(owner, workspace, "OWNER");
        String rawToken = invitationService.createInvitation(
                workspace.getId(),
                invited.getEmail(),
                owner.getId()
        ).token();

        mockMvc.perform(post(ACCEPT_PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(invited))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + rawToken + "\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.userId").value(invited.getId().toString()))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.roles.length()").value(1))
                .andExpect(jsonPath("$.roles[0].code").value("MEMBER"));

        assertEquals("ACCEPTED", stringQuery(
                """
                SELECT status
                FROM workspace_member_invitations
                WHERE workspace_id = ? AND invited_user_id = ?
                """,
                workspace.getId(),
                invited.getId()
        ));
        assertEquals("ACTIVE", stringQuery(
                """
                SELECT status
                FROM workspace_memberships
                WHERE workspace_id = ? AND user_id = ?
                """,
                workspace.getId(),
                invited.getId()
        ));
        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM membership_roles mr
                JOIN workspace_memberships m ON m.id = mr.membership_id
                JOIN roles r ON r.id = mr.role_id
                WHERE m.workspace_id = ?
                  AND m.user_id = ?
                  AND r.code = 'MEMBER'
                """,
                workspace.getId(),
                invited.getId()
        ));
        assertEquals(1, count(
                """
                SELECT COUNT(*)
                FROM audit_logs
                WHERE workspace_id = ?
                  AND action = 'WORKSPACE_MEMBER_INVITATION_ACCEPTED'
                """,
                workspace.getId()
        ));
    }

    @Test
    void shouldReturnSameGenericBadRequestForEveryInvalidInvitationAttempt()
            throws Exception {
        Workspace workspace = createWorkspace("http-invalid");
        Workspace otherWorkspace = createWorkspace("http-invalid-other");
        UserAccount owner = createActiveUser("http-invalid-owner");
        UserAccount invited = createActiveUser("http-invalid-invited");
        UserAccount otherUser = createActiveUser("http-invalid-other-user");
        createMembership(owner, workspace, "OWNER");
        String rawToken = invitationService.createInvitation(
                workspace.getId(),
                invited.getEmail(),
                owner.getId()
        ).token();

        String unknownTokenBody = performAccept(
                workspace.getId(), invited, "unknown-" + UUID.randomUUID()
        )
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("INVALID_WORKSPACE_INVITATION"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        String wrongUserBody = performAccept(workspace.getId(), otherUser, rawToken)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_WORKSPACE_INVITATION"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        String wrongWorkspaceBody = performAccept(
                otherWorkspace.getId(), invited, rawToken
        )
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_WORKSPACE_INVITATION"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        acceptanceService.acceptInvitation(
                workspace.getId(),
                invited.getId(),
                rawToken
        );

        String alreadyAcceptedBody = performAccept(
                workspace.getId(), invited, rawToken
        )
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_WORKSPACE_INVITATION"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertEquals(unknownTokenBody, wrongUserBody);
        assertEquals(unknownTokenBody, wrongWorkspaceBody);
        assertEquals(unknownTokenBody, alreadyAcceptedBody);
        assertFalse(unknownTokenBody.contains("TOKEN_NOT_FOUND"));
        assertFalse(unknownTokenBody.contains("WRONG_USER"));
        assertFalse(unknownTokenBody.contains("WRONG_WORKSPACE"));
        assertFalse(unknownTokenBody.contains("ALREADY_ACCEPTED"));
        assertFalse(unknownTokenBody.contains(invited.getEmail()));
    }

    @Test
    void shouldReturnGenericServerErrorForInvitedMembershipWithRoles()
            throws Exception {
        Workspace workspace = createWorkspace("http-invariant");
        UserAccount owner = createActiveUser("http-invariant-owner");
        UserAccount invited = createActiveUser("http-invariant-invited");
        createMembership(owner, workspace, "OWNER");
        String rawToken = invitationService.createInvitation(
                workspace.getId(),
                invited.getEmail(),
                owner.getId()
        ).token();

        UUID adminRoleId = jdbcTemplate.queryForObject(
                "SELECT id FROM roles WHERE code = 'ADMIN'",
                UUID.class
        );
        jdbcTemplate.update(
                """
                INSERT INTO membership_roles (membership_id, role_id)
                SELECT m.id, ?
                FROM workspace_memberships m
                WHERE m.workspace_id = ? AND m.user_id = ?
                """,
                adminRoleId,
                workspace.getId(),
                invited.getId()
        );

        String body = performAccept(workspace.getId(), invited, rawToken)
                .andExpect(status().isInternalServerError())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("INTERNAL_SERVER_ERROR"))
                .andExpect(jsonPath("$.title").value("Internal server error"))
                .andExpect(jsonPath("$.detail")
                        .value("An unexpected error occurred."))
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertFalse(body.contains("INVITED_MEMBERSHIP_HAS_ROLES"));
        assertEquals("PENDING", stringQuery(
                """
                SELECT status
                FROM workspace_member_invitations
                WHERE workspace_id = ? AND invited_user_id = ?
                """,
                workspace.getId(),
                invited.getId()
        ));
    }

    @Test
    void shouldRequireJwtForInvitationEndpoints() throws Exception {
        mockMvc.perform(post(CREATE_PATH, UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"invitee@example.test\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        mockMvc.perform(post(ACCEPT_PATH, UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"some-token\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void shouldRejectInvalidRequestBodiesOverHttp() throws Exception {
        Workspace workspace = createWorkspace("http-validation");
        UserAccount owner = createActiveUser("http-validation-owner");
        createMembership(owner, workspace, "OWNER");

        mockMvc.perform(post(CREATE_PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"not-an-email\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(post(ACCEPT_PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void shouldDeleteTemporaryJwtKeyFiles() throws IOException {
        TestJwtKeys keys = TestJwtKeys.create();

        assertTrue(Files.exists(keys.privateKeyPath()));
        assertTrue(Files.exists(keys.publicKeyPath()));

        keys.delete();

        assertFalse(Files.exists(keys.privateKeyPath()));
        assertFalse(Files.exists(keys.publicKeyPath()));
        assertFalse(Files.exists(keys.privateKeyPath().getParent()));
    }

    private ResultActions performAccept(
            UUID workspaceId,
            UserAccount user,
            String token
    ) throws Exception {
        return mockMvc.perform(post(ACCEPT_PATH, workspaceId)
                .header(HttpHeaders.AUTHORIZATION, bearerToken(user))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\"}"));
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

    private UserAccount createPendingUser(String prefix) {
        return userAccountRepository.saveAndFlush(
                new UserAccount(
                        prefix + "-" + UUID.randomUUID() + "@example.test",
                        "HTTP " + prefix,
                        passwordEncoder.encode("Test-Password-123!")
                )
        );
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

    private String stringQuery(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, String.class, args);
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
                        "affiliateos-membership-invitation-http-jwt-"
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
