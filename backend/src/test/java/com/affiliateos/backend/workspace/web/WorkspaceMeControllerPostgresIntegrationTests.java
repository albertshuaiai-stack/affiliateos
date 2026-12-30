package com.affiliateos.backend.workspace.web;

import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@AutoConfigureMockMvc
@Testcontainers
class WorkspaceMeControllerPostgresIntegrationTests {

    private static final String TEST_JWT_KEY_ID = "affiliateos-local-2026";
    private static final String PATH = "/api/v1/workspaces/{workspaceId}/me";
    private static final String MEMBER_ROLES_PATH =
            "/api/v1/workspaces/{workspaceId}/members/{userId}/roles";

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
    void ownerShouldReceiveAllEffectivePermissionsAndRoles() throws Exception {
        Workspace workspace = createWorkspace("owner-me");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");

        String body = mockMvc.perform(get(PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.workspaceId")
                        .value(workspace.getId().toString()))
                .andExpect(jsonPath("$.membershipStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.roleCodes.length()").value(1))
                .andExpect(jsonPath("$.roleCodes[0]").value("OWNER"))
                .andReturn().getResponse().getContentAsString();

        List<String> permissions = permissionsOf(body);
        assertEquals(effectivePermissionCodes(Set.of("OWNER")), permissions);
        assertTrue(permissions.containsAll(List.of(
                "workspace:read",
                "workspace:delete",
                "workspace:transfer_ownership",
                "members:manage",
                "roles:manage",
                "audit:read"
        )));
    }

    @Test
    void adminShouldReceiveAdminPermissionsWithoutOwnerOnlyCodes()
            throws Exception {
        Workspace workspace = createWorkspace("admin-me");
        UserAccount admin = createActiveUser("admin");
        createMembership(admin, workspace, "ADMIN");

        String body = mockMvc.perform(get(PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.membershipStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.roleCodes.length()").value(1))
                .andExpect(jsonPath("$.roleCodes[0]").value("ADMIN"))
                .andReturn().getResponse().getContentAsString();

        List<String> permissions = permissionsOf(body);
        assertEquals(effectivePermissionCodes(Set.of("ADMIN")), permissions);
        assertTrue(permissions.containsAll(List.of(
                "workspace:read",
                "members:manage",
                "roles:manage",
                "audit:read"
        )));
        assertFalse(permissions.contains("workspace:delete"));
        assertFalse(permissions.contains("workspace:transfer_ownership"));
    }

    @Test
    void memberShouldReceiveMemberPermissionsOnly() throws Exception {
        Workspace workspace = createWorkspace("member-me");
        UserAccount member = createActiveUser("member");
        createMembership(member, workspace, "MEMBER");

        String body = mockMvc.perform(get(PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.membershipStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.roleCodes.length()").value(1))
                .andExpect(jsonPath("$.roleCodes[0]").value("MEMBER"))
                .andReturn().getResponse().getContentAsString();

        List<String> permissions = permissionsOf(body);
        assertEquals(effectivePermissionCodes(Set.of("MEMBER")), permissions);
        assertTrue(permissions.containsAll(List.of(
                "workspace:read",
                "members:read",
                "roles:read",
                "profile:read",
                "profile:update"
        )));
        assertFalse(permissions.contains("roles:manage"));
        assertFalse(permissions.contains("members:manage"));
        assertFalse(permissions.contains("members:invite"));
        assertFalse(permissions.contains("audit:read"));
        assertFalse(permissions.contains("workspace:update"));
    }

    @Test
    void multiRoleMembershipShouldReturnUnionOfRoleAndPermissionCodes()
            throws Exception {
        Workspace workspace = createWorkspace("multi-role-me");
        UserAccount user = createActiveUser("multi");
        WorkspaceMembership membership =
                createMembership(user, workspace, "ADMIN");
        membership.assignRole(role("MEMBER"));
        membershipRepository.saveAndFlush(membership);

        String body = mockMvc.perform(get(PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roleCodes.length()").value(2))
                .andExpect(jsonPath("$.roleCodes[0]").value("ADMIN"))
                .andExpect(jsonPath("$.roleCodes[1]").value("MEMBER"))
                .andReturn().getResponse().getContentAsString();

        assertEquals(
                effectivePermissionCodes(Set.of("ADMIN", "MEMBER")),
                permissionsOf(body)
        );
    }

    @Test
    void crossWorkspaceRequestShouldBeForbidden() throws Exception {
        Workspace workspace = createWorkspace("cross-target");
        UserAccount owner = createActiveUser("cross-owner");
        createMembership(owner, workspace, "OWNER");

        Workspace otherWorkspace = createWorkspace("cross-other");
        UserAccount outsider = createActiveUser("outsider");
        createMembership(outsider, otherWorkspace, "OWNER");

        mockMvc.perform(get(PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(outsider)))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
    }

    @Test
    void nonexistentWorkspaceShouldBeIndistinguishableFromCrossWorkspace()
            throws Exception {
        Workspace workspace = createWorkspace("existing-hidden");
        UserAccount owner = createActiveUser("hidden-owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount outsider = createActiveUser("hidden-outsider");

        String crossWorkspace = mockMvc.perform(get(PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(outsider)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"))
                .andReturn().getResponse().getContentAsString();

        String nonexistent = mockMvc.perform(get(PATH, UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(outsider)))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"))
                .andReturn().getResponse().getContentAsString();

        String crossCode = JsonPath.read(crossWorkspace, "$.code");
        String missingCode = JsonPath.read(nonexistent, "$.code");
        String crossTitle = JsonPath.read(crossWorkspace, "$.title");
        String missingTitle = JsonPath.read(nonexistent, "$.title");

        assertEquals(crossCode, missingCode);
        assertEquals(crossTitle, missingTitle);
    }

    @Test
    void inactiveMembershipShouldBeForbidden() throws Exception {
        Workspace workspace = createWorkspace("inactive-membership");

        UserAccount suspended = createActiveUser("suspended");
        WorkspaceMembership suspendedMembership =
                createMembership(suspended, workspace, "MEMBER");
        suspendedMembership.suspend();
        membershipRepository.saveAndFlush(suspendedMembership);

        UserAccount invited = createActiveUser("invited");
        membershipRepository.saveAndFlush(
                WorkspaceMembership.invited(workspace, invited)
        );

        UserAccount removed = createActiveUser("removed");
        WorkspaceMembership removedMembership =
                createMembership(removed, workspace, "MEMBER");
        removedMembership.remove();
        membershipRepository.saveAndFlush(removedMembership);

        for (UserAccount user : List.of(suspended, invited, removed)) {
            mockMvc.perform(get(PATH, workspace.getId())
                            .header(HttpHeaders.AUTHORIZATION, bearerToken(user)))
                    .andExpect(status().isForbidden())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.code")
                            .value("WORKSPACE_ACCESS_DENIED"));
        }
    }

    @Test
    void suspendedWorkspaceShouldBeForbiddenEvenForActiveOwner()
            throws Exception {
        Workspace workspace = createWorkspace("suspended-workspace");
        UserAccount owner = createActiveUser("suspended-ws-owner");
        createMembership(owner, workspace, "OWNER");

        workspace.suspend();
        workspaceRepository.saveAndFlush(workspace);

        mockMvc.perform(get(PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
    }

    @Test
    void unauthenticatedRequestShouldReturn401() throws Exception {
        mockMvc.perform(get(PATH, UUID.randomUUID()))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void tokenWithInvalidSubjectShouldBeRejected() throws Exception {
        mockMvc.perform(get(PATH, UUID.randomUUID())
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearerTokenForSubject("not-a-uuid")
                        ))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void permissionContextShouldReflectRoleChangeOnNextRequest()
            throws Exception {
        Workspace workspace = createWorkspace("role-change-me");
        UserAccount owner = createActiveUser("role-change-owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount target = createActiveUser("role-change-target");
        createMembership(target, workspace, "MEMBER");

        mockMvc.perform(get(PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(target)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roleCodes.length()").value(1))
                .andExpect(jsonPath("$.roleCodes[0]").value("MEMBER"));

        mockMvc.perform(put(MEMBER_ROLES_PATH, workspace.getId(), target.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleCodes\":[\"ADMIN\"]}"))
                .andExpect(status().isOk());

        String body = mockMvc.perform(get(PATH, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(target)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.roleCodes.length()").value(1))
                .andExpect(jsonPath("$.roleCodes[0]").value("ADMIN"))
                .andReturn().getResponse().getContentAsString();

        assertEquals(
                effectivePermissionCodes(Set.of("ADMIN")),
                permissionsOf(body)
        );
    }

    @SuppressWarnings("unchecked")
    private List<String> permissionsOf(String body) {
        return (List<String>) JsonPath.read(body, "$.permissions");
    }

    private List<String> effectivePermissionCodes(Set<String> roleCodes) {
        return roleCodes.stream()
                .flatMap(code -> jdbcTemplate.queryForList("""
                        SELECT p.code
                        FROM role_permissions rp
                        JOIN roles r ON r.id = rp.role_id
                        JOIN permissions p ON p.id = rp.permission_id
                        WHERE r.code = ?
                        """, String.class, code).stream())
                .distinct()
                .sorted()
                .toList();
    }

    private String bearerToken(UserAccount user) {
        return bearerTokenForSubject(user.getId().toString());
    }

    private String bearerTokenForSubject(String subject) {
        Instant now = Instant.now();

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(JwtTokenConstants.ISSUER)
                .subject(subject)
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .id(UUID.randomUUID().toString())
                .audience(List.of(JwtTokenConstants.AUDIENCE))
                .claim("token_type", JwtTokenConstants.ACCESS_TOKEN_TYPE)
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
                        "ME " + prefix,
                        prefix + "-" + UUID.randomUUID()
                )
        );
    }

    private UserAccount createActiveUser(String prefix) {
        UserAccount user = new UserAccount(
                prefix + "-" + UUID.randomUUID() + "@example.test",
                "ME " + prefix,
                passwordEncoder.encode("Test-Password-123!")
        );
        user.markEmailVerified();
        return userAccountRepository.saveAndFlush(user);
    }

    private Role role(String roleCode) {
        return roleRepository.findByCode(roleCode).orElseThrow();
    }

    private WorkspaceMembership createMembership(
            UserAccount user,
            Workspace workspace,
            String roleCode
    ) {
        WorkspaceMembership membership = new WorkspaceMembership(workspace, user);
        membership.assignRole(role(roleCode));
        return membershipRepository.saveAndFlush(membership);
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
                        "affiliateos-workspace-me-http-jwt-"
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
