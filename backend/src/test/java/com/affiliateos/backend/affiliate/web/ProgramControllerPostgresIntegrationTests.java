package com.affiliateos.backend.affiliate.web;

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
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@AutoConfigureMockMvc
@Testcontainers
class ProgramControllerPostgresIntegrationTests {

    private static final String TEST_JWT_KEY_ID = "affiliateos-local-2026";
    private static final String BASE = "/api/v1/workspaces/{workspaceId}";
    private static final String ACCOUNTS = BASE + "/network-accounts";
    private static final String PROGRAMS = BASE + "/programs";
    private static final String PROGRAM = PROGRAMS + "/{programId}";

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
        registry.add("affiliateos.security.jwt.private-key-path", () -> keys.privateKeyPath().toString());
        registry.add("affiliateos.security.jwt.public-key-path", () -> keys.publicKeyPath().toString());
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
    void shouldManageProgramsEndToEndWithAuditAndStateMachine() throws Exception {
        Workspace workspace = createWorkspace("program-crud");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount admin = createActiveUser("admin");
        createMembership(admin, workspace, "ADMIN");
        UserAccount member = createActiveUser("member");
        createMembership(member, workspace, "MEMBER");
        UUID accountId = createAccount(owner, workspace, "Program account");

        String created = mockMvc.perform(post(PROGRAMS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkAccountId\":\"" + accountId
                                + "\",\"name\":\" Brand program \",\"externalProgramId\":\" ext-1 \""
                                + ",\"advertiserName\":\" Adv \",\"programUrl\":\"https://brand.example\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.workspaceId").value(workspace.getId().toString()))
                .andExpect(jsonPath("$.networkAccountId").value(accountId.toString()))
                .andExpect(jsonPath("$.networkCode").value("bonusarrive"))
                .andExpect(jsonPath("$.externalProgramId").value("ext-1"))
                .andExpect(jsonPath("$.name").value("Brand program"))
                .andExpect(jsonPath("$.advertiserName").value("Adv"))
                .andExpect(jsonPath("$.programUrl").value("https://brand.example"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.source").value("MANUAL"))
                .andReturn().getResponse().getContentAsString();
        UUID programId = UUID.fromString(JsonPath.read(created, "$.id"));
        assertEquals(1, auditCount(workspace.getId(), "AFFILIATE_PROGRAM_CREATED"));
        assertTrue(lastAuditMetadata(workspace.getId(), "AFFILIATE_PROGRAM_CREATED").contains("ext-1"));

        mockMvc.perform(post(PROGRAMS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkAccountId\":\"" + accountId + "\",\"name\":\"Second\",\"status\":\"ACTIVE\"}"))
                .andExpect(status().isCreated());
        assertEquals(2, auditCount(workspace.getId(), "AFFILIATE_PROGRAM_CREATED"));

        mockMvc.perform(post(PROGRAMS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkAccountId\":\"" + accountId + "\",\"name\":\"Dup\",\"externalProgramId\":\"ext-1\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DATA_CONFLICT"));
        mockMvc.perform(post(PROGRAMS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkAccountId\":\"" + UUID.randomUUID() + "\",\"name\":\"Missing account\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NETWORK_ACCOUNT_NOT_FOUND"));
        mockMvc.perform(post(PROGRAMS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkAccountId\":\"" + accountId + "\",\"name\":\"Bad status\",\"status\":\"ARCHIVED\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_AFFILIATE_STATE"));
        mockMvc.perform(post(PROGRAMS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkAccountId\":\"" + accountId + "\",\"name\":\"Bad url\",\"programUrl\":\"javascript:alert(1)\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(post(PROGRAMS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkAccountId\":\"" + accountId + "\",\"name\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(put(ACCOUNTS + "/{accountId}", workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DISABLED\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post(PROGRAMS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkAccountId\":\"" + accountId + "\",\"name\":\"Under disabled account\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_AFFILIATE_STATE"));
        mockMvc.perform(put(ACCOUNTS + "/{accountId}", workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get(PROGRAMS, workspace.getId()).header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20));
        mockMvc.perform(get(PROGRAMS + "?networkAccountId=" + accountId, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(get(PROGRAMS + "?status=ACTIVE", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(get(PROGRAMS + "?status=BOGUS", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(PROGRAMS + "?page=-1", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(PROGRAMS + "?includeArchived=true", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));

        mockMvc.perform(get(PROGRAM, workspace.getId(), programId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Brand program"));

        mockMvc.perform(put(PROGRAM, workspace.getId(), programId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Renamed\",\"advertiserName\":\"\",\"programUrl\":\"https://new.example\",\"status\":\"PAUSED\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.name").value("Renamed"))
                .andExpect(jsonPath("$.advertiserName").isEmpty())
                .andExpect(jsonPath("$.programUrl").value("https://new.example"))
                .andExpect(jsonPath("$.status").value("PAUSED"));
        assertEquals(1, auditCount(workspace.getId(), "AFFILIATE_PROGRAM_UPDATED"));
        String updateMetadata = lastAuditMetadata(workspace.getId(), "AFFILIATE_PROGRAM_UPDATED");
        assertTrue(updateMetadata.contains("changes"));
        assertTrue(updateMetadata.contains("name"));
        assertTrue(updateMetadata.contains("advertiser_name"));
        assertTrue(updateMetadata.contains("program_url"));
        assertTrue(updateMetadata.contains("status"));

        mockMvc.perform(put(PROGRAM, workspace.getId(), programId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Renamed"));
        assertEquals(1, auditCount(workspace.getId(), "AFFILIATE_PROGRAM_UPDATED"));

        mockMvc.perform(put(PROGRAM, workspace.getId(), programId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        mockMvc.perform(put(PROGRAM, workspace.getId(), programId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ENDED\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(put(PROGRAM, workspace.getId(), programId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"PAUSED\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_AFFILIATE_STATE"));
        mockMvc.perform(put(PROGRAM, workspace.getId(), programId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ARCHIVED\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(put(PROGRAM, workspace.getId(), programId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_AFFILIATE_STATE"));
        mockMvc.perform(put(PROGRAM, workspace.getId(), programId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"BOGUS\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(put(PROGRAM, workspace.getId(), programId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(put(PROGRAM, workspace.getId(), UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Missing\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PROGRAM_NOT_FOUND"));

        mockMvc.perform(get(PROGRAMS, workspace.getId()).header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(get(PROGRAMS + "?includeArchived=true", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));

        mockMvc.perform(post(PROGRAMS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkAccountId\":\"" + accountId + "\",\"name\":\"Member program\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(put(PROGRAM, workspace.getId(), programId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Member rename\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
    }

    @Test
    void shouldIsolateProgramsAcrossWorkspaces() throws Exception {
        Workspace workspaceA = createWorkspace("program-a");
        UserAccount ownerA = createActiveUser("owner-a");
        createMembership(ownerA, workspaceA, "OWNER");
        Workspace workspaceB = createWorkspace("program-b");
        UserAccount ownerB = createActiveUser("owner-b");
        createMembership(ownerB, workspaceB, "OWNER");

        UUID accountId = createAccount(ownerA, workspaceA, "Program account A");
        String created = mockMvc.perform(post(PROGRAMS, workspaceA.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkAccountId\":\"" + accountId + "\",\"name\":\"Program A\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID programId = UUID.fromString(JsonPath.read(created, "$.id"));

        mockMvc.perform(get(PROGRAM, workspaceB.getId(), programId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PROGRAM_NOT_FOUND"));
        mockMvc.perform(put(PROGRAM, workspaceB.getId(), programId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Hijack\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PROGRAM_NOT_FOUND"));
        mockMvc.perform(get(PROGRAMS, workspaceB.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerA)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(post(PROGRAMS, workspaceA.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkAccountId\":\"" + accountId + "\",\"name\":\"Cross create\"}"))
                .andExpect(status().isForbidden());
        assertEquals("Program A", stringQuery("SELECT name FROM programs WHERE id = ?", programId));
    }

    private UUID createAccount(UserAccount owner, Workspace workspace, String label) throws Exception {
        String body = mockMvc.perform(post(ACCOUNTS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkId\":\"" + bonusArriveId() + "\",\"label\":\"" + label + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.id"));
    }

    private UUID bonusArriveId() {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM affiliate_networks WHERE code = 'bonusarrive'", UUID.class);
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
        return "Bearer " + jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    private Workspace createWorkspace(String prefix) {
        return workspaceRepository.saveAndFlush(
                new Workspace("HTTP " + prefix, prefix + "-" + UUID.randomUUID()));
    }

    private UserAccount createActiveUser(String prefix) {
        UserAccount user = new UserAccount(
                prefix + "-" + UUID.randomUUID() + "@example.test",
                "HTTP " + prefix,
                passwordEncoder.encode("Test-Password-123!"));
        user.markEmailVerified();
        return userAccountRepository.saveAndFlush(user);
    }

    private WorkspaceMembership createMembership(UserAccount user, Workspace workspace, String roleCode) {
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

    private int auditCount(UUID workspaceId, String action) {
        return count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = ?",
                workspaceId, action);
    }

    private String lastAuditMetadata(UUID workspaceId, String action) {
        return jdbcTemplate.queryForObject(
                "SELECT metadata::text FROM audit_logs WHERE workspace_id = ? AND action = ? "
                        + "ORDER BY created_at DESC, id DESC LIMIT 1",
                String.class, workspaceId, action);
    }

    @AfterAll
    static void deleteTemporaryJwtKeys() throws IOException {
        TestJwtKeysHolder.INSTANCE.delete();
    }

    private record TestJwtKeys(Path privateKeyPath, Path publicKeyPath) {
        private static TestJwtKeys create() {
            try {
                KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
                generator.initialize(2048);
                KeyPair keyPair = generator.generateKeyPair();
                Path directory = Files.createTempDirectory("affiliateos-program-http-jwt-");
                Path privatePath = directory.resolve("jwt-private.pem");
                Path publicPath = directory.resolve("jwt-public.pem");
                writePem(privatePath, "PRIVATE KEY", ((RSAPrivateKey) keyPair.getPrivate()).getEncoded());
                writePem(publicPath, "PUBLIC KEY", ((RSAPublicKey) keyPair.getPublic()).getEncoded());
                return new TestJwtKeys(privatePath, publicPath);
            } catch (GeneralSecurityException | IOException exception) {
                throw new IllegalStateException("Unable to prepare integration-test JWT keys.", exception);
            }
        }

        private static void writePem(Path path, String type, byte[] encodedKey) throws IOException {
            String pem = "-----BEGIN " + type + "-----\n"
                    + Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(encodedKey)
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
