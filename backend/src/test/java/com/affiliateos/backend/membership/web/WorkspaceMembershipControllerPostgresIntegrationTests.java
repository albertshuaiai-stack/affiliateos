package com.affiliateos.backend.membership.web;

import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.platform.security.JwtTokenConstants;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@AutoConfigureMockMvc
@Testcontainers
@Transactional
class WorkspaceMembershipControllerPostgresIntegrationTests {

    private static final String TEST_JWT_KEY_ID = "affiliateos-local-2026";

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

    @Test
    void shouldRejectListAndDetailRequestsWithoutJwt() throws Exception {
        UUID workspaceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        mockMvc.perform(get("/api/v1/workspaces/{workspaceId}/members", workspaceId))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get(
                        "/api/v1/workspaces/{workspaceId}/members/{userId}",
                        workspaceId,
                        userId
                ))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldReturnMembersWithDefaultPaginationForOwner() throws Exception {
        Workspace workspace = createWorkspace("default-page");
        UserAccount owner = createActiveUser("default-owner");
        UserAccount member = createActiveUser("default-member");

        createMembership(owner, workspace, "OWNER");
        createMembership(member, workspace, "MEMBER");

        mockMvc.perform(get(
                        "/api/v1/workspaces/{workspaceId}/members",
                        workspace.getId()
                )
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearerToken(owner)
                        ))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content.length()").value(2));
    }

    @Test
    void shouldApplyExplicitPaginationParameters() throws Exception {
        Workspace workspace = createWorkspace("explicit-page");
        UserAccount owner = createActiveUser("explicit-owner");
        UserAccount memberOne = createActiveUser("explicit-member-one");
        UserAccount memberTwo = createActiveUser("explicit-member-two");

        createMembership(owner, workspace, "OWNER");
        createMembership(memberOne, workspace, "MEMBER");
        createMembership(memberTwo, workspace, "MEMBER");

        mockMvc.perform(get(
                        "/api/v1/workspaces/{workspaceId}/members",
                        workspace.getId()
                )
                        .param("page", "1")
                        .param("size", "2")
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearerToken(owner)
                        ))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content.length()").value(1));
    }

    @Test
    void shouldRejectInvalidPaginationParameters() throws Exception {
        Workspace workspace = createWorkspace("invalid-page");
        UserAccount owner = createActiveUser("invalid-owner");
        createMembership(owner, workspace, "OWNER");

        String token = bearerToken(owner);

        mockMvc.perform(get(
                        "/api/v1/workspaces/{workspaceId}/members",
                        workspace.getId()
                )
                        .param("page", "-1")
                        .header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid pagination parameters"))
                .andExpect(jsonPath("$.code").value("INVALID_MEMBER_PAGINATION"));

        mockMvc.perform(get(
                        "/api/v1/workspaces/{workspaceId}/members",
                        workspace.getId()
                )
                        .param("size", "0")
                        .header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_MEMBER_PAGINATION"));

        mockMvc.perform(get(
                        "/api/v1/workspaces/{workspaceId}/members",
                        workspace.getId()
                )
                        .param("size", "101")
                        .header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_MEMBER_PAGINATION"));
    }

    @Test
    void shouldReturnMemberDetailsForOwner() throws Exception {
        Workspace workspace = createWorkspace("member-detail");
        UserAccount owner = createActiveUser("detail-owner");
        UserAccount member = createActiveUser("detail-member");

        createMembership(owner, workspace, "OWNER");
        createMembership(member, workspace, "MEMBER");

        mockMvc.perform(get(
                        "/api/v1/workspaces/{workspaceId}/members/{userId}",
                        workspace.getId(),
                        member.getId()
                )
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearerToken(owner)
                        ))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(member.getId().toString()))
                .andExpect(jsonPath("$.email").value(member.getEmail()))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.roles[0].code").value("MEMBER"));
    }

    @Test
    void shouldDenyListAccessToAuthenticatedNonMember() throws Exception {
        Workspace workspace = createWorkspace("not-member");
        UserAccount owner = createActiveUser("not-member-owner");
        UserAccount outsider = createActiveUser("not-member-outsider");

        createMembership(owner, workspace, "OWNER");

        mockMvc.perform(get(
                        "/api/v1/workspaces/{workspaceId}/members",
                        workspace.getId()
                )
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearerToken(outsider)
                        ))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
    }

    @Test
    void shouldDenyDetailAccessAcrossWorkspaces() throws Exception {
        Workspace workspaceOne = createWorkspace("cross-one");
        Workspace workspaceTwo = createWorkspace("cross-two");

        UserAccount owner = createActiveUser("cross-owner");
        UserAccount otherWorkspaceMember =
                createActiveUser("cross-other-member");

        createMembership(owner, workspaceOne, "OWNER");
        createMembership(otherWorkspaceMember, workspaceTwo, "MEMBER");

        mockMvc.perform(get(
                        "/api/v1/workspaces/{workspaceId}/members/{userId}",
                        workspaceOne.getId(),
                        otherWorkspaceMember.getId()
                )
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                bearerToken(owner)
                        ))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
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
                        "affiliateos-membership-http-jwt-"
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
