package com.affiliateos.backend.affiliate.web;

import com.affiliateos.backend.affiliate.application.AffiliateCredentialEncryptor;
import com.affiliateos.backend.affiliate.infrastructure.AffiliateNetworkRepository;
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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@AutoConfigureMockMvc
@Testcontainers
class NetworkAccountControllerPostgresIntegrationTests {

    private static final String TEST_JWT_KEY_ID = "affiliateos-local-2026";
    private static final String BASE = "/api/v1/workspaces/{workspaceId}";
    private static final String NETWORKS = BASE + "/affiliate-networks";
    private static final String ACCOUNTS = BASE + "/network-accounts";
    private static final String ACCOUNT = ACCOUNTS + "/{accountId}";
    private static final String CREDENTIALS = ACCOUNT + "/credentials";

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

    @Autowired
    private AffiliateNetworkRepository affiliateNetworkRepository;

    @Autowired
    private AffiliateCredentialEncryptor credentialEncryptor;

    @Test
    void shouldListAffiliateNetworksAndEnforceReadPermission() throws Exception {
        Workspace workspace = createWorkspace("net-list");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount member = createActiveUser("member");
        createMembership(member, workspace, "MEMBER");
        UserAccount outsider = createActiveUser("outsider");

        mockMvc.perform(get(NETWORKS, workspace.getId()).header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].code").value("bonusarrive"))
                .andExpect(jsonPath("$[0].name").value("BonusArrive"))
                .andExpect(jsonPath("$[0].defaultCurrency").value("USD"))
                .andExpect(jsonPath("$[0].websiteUrl").value("https://www.bonusarrive.com"))
                .andExpect(jsonPath("$[0].status").value("ACTIVE"));

        mockMvc.perform(get(NETWORKS, workspace.getId()).header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        mockMvc.perform(get(NETWORKS + "?status=ACTIVE", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
        mockMvc.perform(get(NETWORKS + "?status=ARCHIVED", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(get(NETWORKS + "?status=BOGUS", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(get(NETWORKS, workspace.getId()).header(HttpHeaders.AUTHORIZATION, bearerToken(outsider)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(get(NETWORKS, workspace.getId()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldManageNetworkAccountsEndToEndWithAudit() throws Exception {
        Workspace workspace = createWorkspace("acct-manage");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount admin = createActiveUser("admin");
        createMembership(admin, workspace, "ADMIN");
        UserAccount member = createActiveUser("member");
        createMembership(member, workspace, "MEMBER");
        UUID networkId = bonusArriveId();

        String createdBody = mockMvc.perform(post(ACCOUNTS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkId\":\"" + networkId + "\",\"label\":\" Main account \",\"externalAccountId\":\" ext-4216 \"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.networkCode").value("bonusarrive"))
                .andExpect(jsonPath("$.label").value("Main account"))
                .andExpect(jsonPath("$.externalAccountId").value("ext-4216"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.credentialStatus").value("NOT_CONFIGURED"))
                .andExpect(jsonPath("$.syncStatus").value("NEVER_SYNCED"))
                .andReturn().getResponse().getContentAsString();
        UUID accountId = UUID.fromString(JsonPath.read(createdBody, "$.id"));
        assertEquals(1, auditCount(workspace.getId(), "AFFILIATE_NETWORK_ACCOUNT_CREATED"));
        assertEquals("bonusarrive", stringQuery("SELECT adapter_code FROM network_accounts WHERE id = ?", accountId));
        assertEquals("v1", stringQuery("SELECT adapter_version FROM network_accounts WHERE id = ?", accountId));
        String createMetadata = lastAuditMetadata(workspace.getId(), "AFFILIATE_NETWORK_ACCOUNT_CREATED");
        assertTrue(createMetadata.contains("networkCode"));
        assertTrue(createMetadata.contains("bonusarrive"));

        mockMvc.perform(post(ACCOUNTS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkId\":\"" + networkId + "\",\"label\":\"Second\"}"))
                .andExpect(status().isCreated());
        assertEquals(2, auditCount(workspace.getId(), "AFFILIATE_NETWORK_ACCOUNT_CREATED"));

        mockMvc.perform(post(ACCOUNTS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkId\":\"" + networkId + "\",\"label\":\"Main account\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DATA_CONFLICT"));
        mockMvc.perform(post(ACCOUNTS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkId\":\"" + networkId + "\",\"label\":\"Third\",\"externalAccountId\":\"ext-4216\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DATA_CONFLICT"));
        mockMvc.perform(post(ACCOUNTS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkId\":\"" + UUID.randomUUID() + "\",\"label\":\"Unknown network\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("AFFILIATE_NETWORK_NOT_FOUND"));
        mockMvc.perform(post(ACCOUNTS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkId\":\"" + networkId + "\",\"label\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(get(ACCOUNTS, workspace.getId()).header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20));
        mockMvc.perform(get(ACCOUNTS + "?networkId=" + networkId, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(get(ACCOUNTS + "?status=ACTIVE", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(get(ACCOUNTS + "?status=DISABLED", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get(ACCOUNTS + "?status=BOGUS", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(ACCOUNTS + "?page=-1", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(ACCOUNTS + "?size=101", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(get(ACCOUNT, workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(accountId.toString()))
                .andExpect(jsonPath("$.label").value("Main account"))
                .andExpect(jsonPath("$.credentialStatus").value("NOT_CONFIGURED"));

        mockMvc.perform(put(ACCOUNT, workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"label\":\"Renamed\",\"externalAccountId\":\"\",\"status\":\"DISABLED\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.label").value("Renamed"))
                .andExpect(jsonPath("$.externalAccountId").isEmpty())
                .andExpect(jsonPath("$.status").value("DISABLED"));
        assertEquals(1, auditCount(workspace.getId(), "AFFILIATE_NETWORK_ACCOUNT_UPDATED"));
        String updateMetadata = lastAuditMetadata(workspace.getId(), "AFFILIATE_NETWORK_ACCOUNT_UPDATED");
        assertTrue(updateMetadata.contains("\"changes\""));
        assertTrue(updateMetadata.contains("label"));
        assertTrue(updateMetadata.contains("external_account_id"));
        assertTrue(updateMetadata.contains("status"));
        assertEquals("DISABLED", stringQuery("SELECT status FROM network_accounts WHERE id = ?", accountId));

        mockMvc.perform(put(ACCOUNT, workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.label").value("Renamed"));
        assertEquals(1, auditCount(workspace.getId(), "AFFILIATE_NETWORK_ACCOUNT_UPDATED"));

        mockMvc.perform(put(ACCOUNT, workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"BOGUS\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(put(ACCOUNT, workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"label\":\"Second\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DATA_CONFLICT"));
        assertEquals("Renamed", stringQuery("SELECT label FROM network_accounts WHERE id = ?", accountId));

        mockMvc.perform(get(ACCOUNT, workspace.getId(), UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NETWORK_ACCOUNT_NOT_FOUND"));
    }

    @Test
    void shouldEnforceRoleMatrixForAccountsAndCredentials() throws Exception {
        Workspace workspace = createWorkspace("acct-roles");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount admin = createActiveUser("admin");
        createMembership(admin, workspace, "ADMIN");
        UserAccount member = createActiveUser("member");
        createMembership(member, workspace, "MEMBER");
        UserAccount outsider = createActiveUser("outsider");

        String body = mockMvc.perform(post(ACCOUNTS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkId\":\"" + bonusArriveId() + "\",\"label\":\"Role account\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID accountId = UUID.fromString(JsonPath.read(body, "$.id"));

        mockMvc.perform(put(ACCOUNT, workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"label\":\"Admin renamed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.label").value("Admin renamed"));

        mockMvc.perform(put(CREDENTIALS, workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"credentials\":{\"apiKey\":\"secret-admin\"}}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(delete(CREDENTIALS, workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        assertEquals(0, count("SELECT COUNT(*) FROM network_account_credentials WHERE account_id = ?", accountId));
        assertEquals(0, auditCount(workspace.getId(), "AFFILIATE_ACCOUNT_CREDENTIALS_SET"));

        mockMvc.perform(post(ACCOUNTS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkId\":\"" + bonusArriveId() + "\",\"label\":\"Member account\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(put(ACCOUNT, workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"label\":\"Member renamed\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(put(CREDENTIALS, workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"credentials\":{\"apiKey\":\"secret-member\"}}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));

        mockMvc.perform(get(ACCOUNTS, workspace.getId()).header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(get(ACCOUNT, workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.label").value("Admin renamed"));

        mockMvc.perform(get(ACCOUNTS, workspace.getId()).header(HttpHeaders.AUTHORIZATION, bearerToken(outsider)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));

        mockMvc.perform(put(CREDENTIALS, workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"credentials\":{\"apiKey\":\"secret-owner\"}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.credentialStatus").value("CONFIGURED"));
        mockMvc.perform(delete(CREDENTIALS, workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isNoContent());
    }

    @Test
    void shouldEncryptCredentialsNeverExposeSecretsAndRotate() throws Exception {
        Workspace workspace = createWorkspace("acct-secret");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");

        String createdBody = mockMvc.perform(post(ACCOUNTS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkId\":\"" + bonusArriveId() + "\",\"label\":\"Secret account\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID accountId = UUID.fromString(JsonPath.read(createdBody, "$.id"));

        String putBody = mockMvc.perform(put(CREDENTIALS, workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"credentials\":{\"apiKey\":\"super-secret-key\",\"publisherId\":\"4216\"}}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.credentialStatus").value("CONFIGURED"))
                .andExpect(jsonPath("$.credentialVersion").value(1))
                .andExpect(jsonPath("$.updatedAt").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        assertFalse(putBody.contains("super-secret-key"));
        assertFalse(putBody.contains("apiKey"));

        assertEquals(1, count("SELECT COUNT(*) FROM network_account_credentials WHERE account_id = ?", accountId));
        assertEquals(1, intQuery("SELECT credential_version FROM network_account_credentials WHERE account_id = ?", accountId));
        assertEquals(1, intQuery("SELECT credential_schema_version FROM network_account_credentials WHERE account_id = ?", accountId));
        assertEquals("test-v1", stringQuery("SELECT key_version FROM network_account_credentials WHERE account_id = ?", accountId));
        assertEquals(12, intQuery("SELECT octet_length(payload_nonce) FROM network_account_credentials WHERE account_id = ?", accountId));

        byte[] ciphertext = jdbcTemplate.queryForObject(
                "SELECT payload_ciphertext FROM network_account_credentials WHERE account_id = ?",
                (rs, rowNum) -> rs.getBytes(1), accountId);
        byte[] nonce = jdbcTemplate.queryForObject(
                "SELECT payload_nonce FROM network_account_credentials WHERE account_id = ?",
                (rs, rowNum) -> rs.getBytes(1), accountId);
        assertNotNull(ciphertext);
        assertNotNull(nonce);
        assertFalse(containsBytes(ciphertext, "super-secret-key".getBytes(StandardCharsets.UTF_8)));

        byte[] decrypted = credentialEncryptor.decrypt(workspace.getId(), accountId, 1, ciphertext, nonce, "test-v1");
        String decryptedJson = new String(decrypted, StandardCharsets.UTF_8);
        assertTrue(decryptedJson.contains("\"apiKey\":\"super-secret-key\""));
        assertTrue(decryptedJson.contains("\"publisherId\":\"4216\""));
        assertThrows(IllegalArgumentException.class, () -> credentialEncryptor.decrypt(
                UUID.randomUUID(), accountId, 1, ciphertext, nonce, "test-v1"));
        assertThrows(IllegalArgumentException.class, () -> credentialEncryptor.decrypt(
                workspace.getId(), UUID.randomUUID(), 1, ciphertext, nonce, "test-v1"));
        assertThrows(IllegalArgumentException.class, () -> credentialEncryptor.decrypt(
                workspace.getId(), accountId, 2, ciphertext, nonce, "test-v1"));

        assertEquals(1, auditCount(workspace.getId(), "AFFILIATE_ACCOUNT_CREDENTIALS_SET"));
        String auditMetadata = lastAuditMetadata(workspace.getId(), "AFFILIATE_ACCOUNT_CREDENTIALS_SET");
        assertTrue(auditMetadata.contains("credentialVersion"));
        assertFalse(auditMetadata.contains("super-secret-key"));

        String getBody = mockMvc.perform(get(ACCOUNT, workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.credentialStatus").value("CONFIGURED"))
                .andReturn().getResponse().getContentAsString();
        assertFalse(getBody.contains("super-secret-key"));
        assertFalse(getBody.contains("apiKey"));

        mockMvc.perform(put(CREDENTIALS, workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"credentials\":{\"apiKey\":\"rotated-secret\"}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.credentialVersion").value(2));
        assertEquals(2, auditCount(workspace.getId(), "AFFILIATE_ACCOUNT_CREDENTIALS_SET"));
        byte[] rotatedCiphertext = jdbcTemplate.queryForObject(
                "SELECT payload_ciphertext FROM network_account_credentials WHERE account_id = ?",
                (rs, rowNum) -> rs.getBytes(1), accountId);
        byte[] rotatedNonce = jdbcTemplate.queryForObject(
                "SELECT payload_nonce FROM network_account_credentials WHERE account_id = ?",
                (rs, rowNum) -> rs.getBytes(1), accountId);
        byte[] rotatedPlaintext = credentialEncryptor.decrypt(
                workspace.getId(), accountId, 1, rotatedCiphertext, rotatedNonce, "test-v1");
        assertTrue(new String(rotatedPlaintext, StandardCharsets.UTF_8).contains("rotated-secret"));

        mockMvc.perform(delete(CREDENTIALS, workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Cache-Control", "no-store"));
        assertEquals(0, count("SELECT COUNT(*) FROM network_account_credentials WHERE account_id = ?", accountId));
        assertEquals(1, auditCount(workspace.getId(), "AFFILIATE_ACCOUNT_CREDENTIALS_DELETED"));
        mockMvc.perform(get(ACCOUNT, workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.credentialStatus").value("NOT_CONFIGURED"));

        mockMvc.perform(delete(CREDENTIALS, workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isNoContent());
        assertEquals(1, auditCount(workspace.getId(), "AFFILIATE_ACCOUNT_CREDENTIALS_DELETED"));
    }

    @Test
    void shouldRejectInvalidCredentialPayloadsAndCrossWorkspaceAccess() throws Exception {
        Workspace workspace = createWorkspace("acct-validate");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        Workspace otherWorkspace = createWorkspace("acct-other");
        UserAccount otherOwner = createActiveUser("other-owner");
        createMembership(otherOwner, otherWorkspace, "OWNER");

        String body = mockMvc.perform(post(ACCOUNTS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"networkId\":\"" + bonusArriveId() + "\",\"label\":\"Validated account\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID accountId = UUID.fromString(JsonPath.read(body, "$.id"));

        List<String> invalidBodies = List.of(
                "{\"credentials\":{}}",
                "{\"credentials\":null}",
                "{\"credentials\":{\"nested\":{\"a\":\"b\"}}}",
                "{\"credentials\":{\"list\":[\"x\"]}}",
                "{\"credentials\":{\"nullValue\":null}}",
                "{\"credentials\":{\"big\":\"" + "x".repeat(5000) + "\"}}"
        );
        for (String invalidBody : invalidBodies) {
            mockMvc.perform(put(CREDENTIALS, workspace.getId(), accountId)
                            .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(invalidBody))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }

        StringBuilder tooManyKeys = new StringBuilder("{\"credentials\":{");
        for (int i = 0; i < 33; i++) {
            if (i > 0) {
                tooManyKeys.append(',');
            }
            tooManyKeys.append("\"k").append(i).append("\":\"v\"");
        }
        tooManyKeys.append("}}");
        mockMvc.perform(put(CREDENTIALS, workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tooManyKeys.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        StringBuilder tooLarge = new StringBuilder("{\"credentials\":{");
        for (int i = 0; i < 5; i++) {
            if (i > 0) {
                tooLarge.append(',');
            }
            tooLarge.append("\"k").append(i).append("\":\"").append("y".repeat(4000)).append("\"");
        }
        tooLarge.append("}}");
        mockMvc.perform(put(CREDENTIALS, workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tooLarge.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        assertEquals(0, count("SELECT COUNT(*) FROM network_account_credentials WHERE account_id = ?", accountId));
        assertEquals(0, auditCount(workspace.getId(), "AFFILIATE_ACCOUNT_CREDENTIALS_SET"));

        mockMvc.perform(get(ACCOUNT, otherWorkspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(otherOwner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NETWORK_ACCOUNT_NOT_FOUND"));
        mockMvc.perform(put(ACCOUNT, otherWorkspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(otherOwner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"label\":\"Hijack\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NETWORK_ACCOUNT_NOT_FOUND"));
        mockMvc.perform(put(CREDENTIALS, otherWorkspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(otherOwner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"credentials\":{\"apiKey\":\"hijack\"}}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NETWORK_ACCOUNT_NOT_FOUND"));
        mockMvc.perform(delete(CREDENTIALS, otherWorkspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(otherOwner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NETWORK_ACCOUNT_NOT_FOUND"));
        mockMvc.perform(get(ACCOUNTS, otherWorkspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));

        assertEquals("Validated account", stringQuery("SELECT label FROM network_accounts WHERE id = ?", accountId));
        assertEquals(0, count("SELECT COUNT(*) FROM network_account_credentials WHERE account_id = ?", accountId));
        assertEquals(0, auditCount(otherWorkspace.getId(), "AFFILIATE_NETWORK_ACCOUNT_UPDATED"));
        assertEquals(0, auditCount(otherWorkspace.getId(), "AFFILIATE_ACCOUNT_CREDENTIALS_SET"));
    }

    @Test
    void shouldRejectAccountCreationWhenNetworkIsArchived() throws Exception {
        Workspace workspace = createWorkspace("acct-archived-network");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UUID networkId = bonusArriveId();
        jdbcTemplate.update("UPDATE affiliate_networks SET status = 'ARCHIVED' WHERE id = ?", networkId);
        try {
            mockMvc.perform(post(ACCOUNTS, workspace.getId())
                            .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"networkId\":\"" + networkId + "\",\"label\":\"Blocked account\"}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("INVALID_AFFILIATE_STATE"));
            assertEquals(0, count("SELECT COUNT(*) FROM network_accounts WHERE workspace_id = ?", workspace.getId()));
            assertEquals(0, auditCount(workspace.getId(), "AFFILIATE_NETWORK_ACCOUNT_CREATED"));
        } finally {
            jdbcTemplate.update("UPDATE affiliate_networks SET status = 'ACTIVE' WHERE id = ?", networkId);
        }
    }

    private UUID bonusArriveId() {
        return affiliateNetworkRepository.findByCode("bonusarrive").orElseThrow().getId();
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

    private int intQuery(String sql, Object... args) {
        Integer result = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return result == null ? 0 : result;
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

    private static boolean containsBytes(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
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
                Path directory = Files.createTempDirectory("affiliateos-affiliate-http-jwt-");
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
