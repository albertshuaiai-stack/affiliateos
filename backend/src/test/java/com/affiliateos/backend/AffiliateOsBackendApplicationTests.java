package com.affiliateos.backend;

import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.domain.MembershipStatus;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.platform.security.JwtTokenConstants;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import java.sql.Connection;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@AutoConfigureMockMvc
@Testcontainers
class AffiliateOsBackendApplicationTests {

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
    private DataSource dataSource;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private WorkspaceMembershipRepository membershipRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void anonymousGetHealthShouldBeAllowed() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk());
    }

    @Test
    void anonymousGetInfoShouldRequireAuthentication() throws Exception {
        mockMvc.perform(get("/actuator/info"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void anonymousPostHealthShouldRequireAuthentication() throws Exception {
        mockMvc.perform(post("/actuator/health"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void anonymousWorkspaceCreationShouldRequireAuthentication()
            throws Exception {
        mockMvc.perform(post("/api/v1/workspaces")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Anonymous Workspace"}
                                """))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void anonymousWorkspaceListShouldRequireAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/workspaces"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void anonymousWorkspaceDetailsShouldRequireAuthentication()
            throws Exception {
        mockMvc.perform(get(
                        "/api/v1/workspaces/"
                                + UUID.randomUUID()
                ))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void activeUserShouldCreateWorkspaceAndDisabledUserShouldLoseAccess()
            throws Exception {

        long workspaceCountBefore = workspaceRepository.count();

        String email = "workspace-integration-" + UUID.randomUUID()
                + "@example.test";

        UserAccount user = new UserAccount(
                email,
                "Workspace Integration",
                passwordEncoder.encode("Test-Password-123!")
        );
        user.markEmailVerified();
        user = userAccountRepository.saveAndFlush(user);

        UUID userId = user.getId();
        String accessToken = createAccessToken(userId, email);

        mockMvc.perform(post("/api/v1/workspaces")
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer " + accessToken
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Real JWT Integration Workspace"}
                                """))
                .andExpect(status().isCreated());

        assertEquals(
                workspaceCountBefore + 1,
                workspaceRepository.count(),
                "Successful request must persist exactly one workspace."
        );

        TransactionTemplate transactionTemplate =
                new TransactionTemplate(transactionManager);

        Boolean ownerMembershipCreated = transactionTemplate.execute(status -> {
            var memberships = membershipRepository.findAllByUser_Id(userId);

            if (memberships.size() != 1) {
                return false;
            }

            var membership = memberships.get(0);

            boolean ownerRoleAssigned = membership.getRoles().stream()
                    .map(Role::getCode)
                    .anyMatch("OWNER"::equals);

            boolean workspacePersisted =
                    workspaceRepository.existsById(
                            membership.getWorkspace().getId()
                    );

            return membership.getStatus() == MembershipStatus.ACTIVE
                    && ownerRoleAssigned
                    && workspacePersisted;
        });

        assertTrue(
                Boolean.TRUE.equals(ownerMembershipCreated),
                "Created workspace must have an ACTIVE membership with OWNER role."
        );

        UUID workspaceId = transactionTemplate.execute(status ->
                membershipRepository.findAllByUser_Id(userId).stream()
                        .findFirst()
                        .map(membership -> membership.getWorkspace().getId())
                        .orElse(null)
        );

        assertTrue(workspaceId != null, "Created workspace ID must exist.");

        mockMvc.perform(get("/api/v1/workspaces")
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer " + accessToken
                        ))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(workspaceId.toString()))
                .andExpect(jsonPath("$[0].name")
                        .value("Real JWT Integration Workspace"))
                .andExpect(jsonPath("$[0].slug").isNotEmpty())
                .andExpect(jsonPath("$[0].status").value("ACTIVE"));

        mockMvc.perform(get("/api/v1/workspaces/" + workspaceId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer " + accessToken
                        ))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(workspaceId.toString()))
                .andExpect(jsonPath("$.name")
                        .value("Real JWT Integration Workspace"))
                .andExpect(jsonPath("$.slug").isNotEmpty())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        String otherEmail = "workspace-outsider-" + UUID.randomUUID()
                + "@example.test";
        UserAccount otherUser = new UserAccount(
                otherEmail,
                "Workspace Outsider",
                passwordEncoder.encode("Test-Password-123!")
        );
        otherUser.markEmailVerified();
        otherUser = userAccountRepository.saveAndFlush(otherUser);

        String otherAccessToken =
                createAccessToken(otherUser.getId(), otherEmail);

        mockMvc.perform(get("/api/v1/workspaces/" + workspaceId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer " + otherAccessToken
                        ))
                .andExpect(status().isForbidden());

        user.disable();
        userAccountRepository.saveAndFlush(user);

        mockMvc.perform(post("/api/v1/workspaces")
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer " + accessToken
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Must Be Rejected"}
                                """))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/workspaces")
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer " + accessToken
                        ))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/workspaces/" + workspaceId)
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer " + accessToken
                        ))
                .andExpect(status().isUnauthorized());

        assertEquals(
                workspaceCountBefore + 1,
                workspaceRepository.count(),
                "Rejected request must not create another workspace."
        );
    }

    @Test
    void contextLoads() throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            assertTrue(connection.isValid(5));
        }
    }

    private String createAccessToken(UUID userId, String email) {
        Instant now = Instant.now();

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(JwtTokenConstants.ISSUER)
                .subject(userId.toString())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .id(UUID.randomUUID().toString())
                .audience(List.of(JwtTokenConstants.AUDIENCE))
                .claim("token_type", JwtTokenConstants.ACCESS_TOKEN_TYPE)
                .claim("email", email)
                .build();

        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256)
                .type("JWT")
                .keyId(TEST_JWT_KEY_ID)
                .build();

        return jwtEncoder.encode(
                JwtEncoderParameters.from(header, claims)
        ).getTokenValue();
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
                        "affiliateos-integration-jwt-"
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
