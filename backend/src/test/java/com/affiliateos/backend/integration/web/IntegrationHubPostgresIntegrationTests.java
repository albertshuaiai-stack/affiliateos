package com.affiliateos.backend.integration.web;

import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.integration.application.SyncRunExecutor;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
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
class IntegrationHubPostgresIntegrationTests {

    private static final String TEST_JWT_KEY_ID = "affiliateos-local-2026";
    private static final String BASE = "/api/v1/workspaces/{workspaceId}";
    private static final String PROVIDERS = BASE + "/integration-providers";
    private static final String INTEGRATIONS = BASE + "/integrations";
    private static final String INTEGRATION =
            BASE + "/integrations/{connectionId}";
    private static final String CREDENTIAL =
            BASE + "/integrations/{connectionId}/credentials/{kind}";
    private static final String TEST_CONNECTION =
            BASE + "/integrations/{connectionId}/test";
    private static final String TRIGGER_SYNC =
            BASE + "/integrations/{connectionId}/sync";
    private static final String CONNECTION_SYNC_RUNS =
            BASE + "/integrations/{connectionId}/sync-runs";
    private static final String SYNC_RUN = BASE + "/sync-runs/{syncRunId}";

    private static final String VALID_CONFIG =
            "\"config\":{\"customerId\":\"1234567890\",\"timezone\":\"UTC\",\"currency\":\"USD\"}";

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

    @Autowired
    private SyncRunExecutor syncRunExecutor;

    @Test
    void providerCatalogShouldBeSeededAndReadableByMember() throws Exception {
        Workspace workspace = createWorkspace("providers");
        UserAccount member = createActiveUser("provider-member");
        createMembership(member, workspace, "MEMBER");

        mockMvc.perform(get(PROVIDERS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].code").value("google_ads"))
                .andExpect(jsonPath("$[0].name").value("Google Ads"))
                .andExpect(jsonPath("$[0].kind").value("AD_PLATFORM"))
                .andExpect(jsonPath("$[0].authTypes[0]").value("OAUTH2"))
                .andExpect(jsonPath("$[0].capabilities.testConnection").value(true))
                .andExpect(jsonPath("$[0].capabilities.sync").value(false));

        mockMvc.perform(get(PROVIDERS, workspace.getId()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void ownerShouldManageConnectionCredentialsAndManualSync() throws Exception {
        Workspace workspace = createWorkspace("owner-flow");
        UserAccount owner = createActiveUser("owner-flow");
        createMembership(owner, workspace, "OWNER");
        UUID workspaceId = workspace.getId();

        UUID connectionId = createConnection(owner, workspaceId, "Main", "111-222");

        mockMvc.perform(get(INTEGRATION, workspaceId, connectionId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.providerCode").value("google_ads"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.credentialStatus").value("MISSING"))
                .andExpect(jsonPath("$.config.customerId").value("1234567890"));

        // Duplicate name conflicts.
        mockMvc.perform(post(INTEGRATIONS, workspaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(connectionBody("Main", "333-444")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DATA_CONFLICT"));

        // Connection test without credential is rejected.
        mockMvc.perform(post(TEST_CONNECTION, workspaceId, connectionId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CREDENTIAL_NOT_CONFIGURED"));

        // Credential vault: write-only, encrypted, never echoed.
        String credentialResponse = mockMvc.perform(
                        put(CREDENTIAL, workspaceId, connectionId, "OAUTH_TOKEN")
                                .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"payload\":{\"accessToken\":\"test-access-token-value\"}}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.credentialKind").value("OAUTH_TOKEN"))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.credentialStatus").value("CONFIGURED"))
                .andReturn().getResponse().getContentAsString();
        assertFalse(credentialResponse.contains("test-access-token-value"));
        assertFalse(credentialResponse.contains("ciphertext"));

        String ciphertext = jdbcTemplate.queryForObject(
                "SELECT payload_ciphertext::text FROM integration_credentials WHERE connection_id = ?",
                String.class,
                connectionId
        );
        assertNotNull(ciphertext);
        assertFalse(ciphertext.contains("test-access-token-value"));
        String plaintextColumns = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*) FROM information_schema.columns
                WHERE table_name = 'integration_credentials'
                  AND column_name IN ('payload', 'plaintext', 'payload_plaintext')
                """,
                String.class
        );
        assertEquals("0", plaintextColumns);
        assertEquals(1, count(
                "SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'INTEGRATION_CREDENTIAL_SET' AND metadata ->> 'credentialKind' = 'OAUTH_TOKEN' AND metadata ->> 'source' = 'MANUAL' AND (metadata -> 'accessToken') IS NULL AND (SELECT COUNT(*) FROM jsonb_object_keys(metadata)) = 4",
                workspaceId
        ));

        // Test connection succeeds locally (zero outbound calls).
        mockMvc.perform(post(TEST_CONNECTION, workspaceId, connectionId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.errorCode").doesNotExist());

        // Rotation: version+1, previous ACTIVE version revoked.
        mockMvc.perform(put(CREDENTIAL, workspaceId, connectionId, "OAUTH_TOKEN")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payload\":{\"accessToken\":\"rotated-access-token\"}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.credentialStatus").value("CONFIGURED"));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM integration_credentials WHERE connection_id = ? AND status = 'ACTIVE'",
                connectionId
        ));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM integration_credentials WHERE connection_id = ? AND status = 'REVOKED' AND version = 1",
                connectionId
        ));

        // Manual sync: 202 QUEUED + audit + outbox event; single flight 409.
        String syncResponse = mockMvc.perform(post(TRIGGER_SYNC, workspaceId, connectionId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("QUEUED"))
                .andReturn().getResponse().getContentAsString();
        UUID syncRunId = UUID.fromString(JsonPath.read(syncResponse, "$.syncRunId"));

        assertEquals(1, count(
                "SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'INTEGRATION_SYNC_REQUESTED' AND metadata ->> 'syncRunId' = ?",
                workspaceId,
                syncRunId.toString()
        ));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM outbox_events WHERE workspace_id = ? AND event_type = 'integration.sync.requested' AND dedupe_key = ? AND payload ->> 'syncRunId' = ? AND payload ->> 'sourceModule' = 'INTEGRATION'",
                workspaceId,
                syncRunId.toString(),
                syncRunId.toString()
        ));
        mockMvc.perform(post(TRIGGER_SYNC, workspaceId, connectionId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SYNC_ALREADY_RUNNING"));

        // Executor: google_ads pull is not enabled in Phase 1 -> FAILED UNSUPPORTED,
        // connection stays ACTIVE and records the last attempt/error.
        syncRunExecutor.execute(workspaceId, syncRunId);
        mockMvc.perform(get(SYNC_RUN, workspaceId, syncRunId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.errorCode").value("UNSUPPORTED"))
                .andExpect(jsonPath("$.connectionId").value(connectionId.toString()));
        mockMvc.perform(get(INTEGRATION, workspaceId, connectionId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.lastErrorCode").value("UNSUPPORTED"));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM outbox_events WHERE workspace_id = ? AND event_type = 'integration.sync.failed' AND dedupe_key = ? AND payload ->> 'errorCode' = 'UNSUPPORTED'",
                workspaceId,
                syncRunId + ":failed"
        ));

        // The executor is idempotent: a second call does not change the run.
        syncRunExecutor.execute(workspaceId, syncRunId);
        assertEquals(1, count(
                "SELECT COUNT(*) FROM outbox_events WHERE workspace_id = ? AND event_type = 'integration.sync.failed'",
                workspaceId
        ));

        mockMvc.perform(get(CONNECTION_SYNC_RUNS, workspaceId, connectionId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(syncRunId.toString()))
                .andExpect(jsonPath("$.content[0].status").value("FAILED"));

        mockMvc.perform(get(BASE + "/sync-runs", workspaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("providerCode", "google_ads")
                        .param("status", "FAILED")
                        .param("sourceModule", "INTEGRATION")
                        .param("from", "2020-01-01")
                        .param("to", "2099-01-01"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(syncRunId.toString()));

        // Delete credential revokes it and disables the ACTIVE connection.
        mockMvc.perform(delete(CREDENTIAL, workspaceId, connectionId, "OAUTH_TOKEN")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Cache-Control", "no-store"));
        mockMvc.perform(get(INTEGRATION, workspaceId, connectionId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISABLED"))
                .andExpect(jsonPath("$.credentialStatus").value("MISSING"));
        mockMvc.perform(delete(CREDENTIAL, workspaceId, connectionId, "OAUTH_TOKEN")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("INTEGRATION_CREDENTIAL_NOT_FOUND"));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'INTEGRATION_CREDENTIAL_REVOKED'",
                workspaceId
        ));

        // Re-enabling without an active credential is rejected.
        mockMvc.perform(put(INTEGRATION, workspaceId, connectionId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CREDENTIAL_NOT_CONFIGURED"));
    }

    @Test
    void memberShouldReadButNotManageAndAdminCannotManageCredentials()
            throws Exception {
        Workspace workspace = createWorkspace("roles");
        UserAccount owner = createActiveUser("roles-owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount admin = createActiveUser("roles-admin");
        createMembership(admin, workspace, "ADMIN");
        UserAccount member = createActiveUser("roles-member");
        createMembership(member, workspace, "MEMBER");
        UUID workspaceId = workspace.getId();

        UUID connectionId = createConnection(owner, workspaceId, "Shared", null);

        mockMvc.perform(get(INTEGRATIONS, workspaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(connectionId.toString()));

        mockMvc.perform(get(INTEGRATIONS, workspaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .param("providerCode", "google_ads")
                        .param("kind", "AD_PLATFORM")
                        .param("status", "ACTIVE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].credentialStatus").value("MISSING"));

        mockMvc.perform(post(INTEGRATIONS, workspaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(connectionBody("Member", null)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));

        mockMvc.perform(put(CREDENTIAL, workspaceId, connectionId, "OAUTH_TOKEN")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payload\":{\"accessToken\":\"x\"}}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post(TRIGGER_SYNC, workspaceId, connectionId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden());

        // ADMIN can manage connections but not credentials.
        UUID adminConnectionId = UUID.fromString(JsonPath.read(
                mockMvc.perform(post(INTEGRATIONS, workspaceId)
                                .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(connectionBody("Admin", null)))
                        .andExpect(status().isCreated())
                        .andReturn().getResponse().getContentAsString(),
                "$.id"
        ));
        mockMvc.perform(put(CREDENTIAL, workspaceId, adminConnectionId, "OAUTH_TOKEN")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payload\":{\"accessToken\":\"x\"}}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
    }

    @Test
    void shouldValidateRequestsAndRejectUnknownProvider() throws Exception {
        Workspace workspace = createWorkspace("validation");
        UserAccount owner = createActiveUser("validation-owner");
        createMembership(owner, workspace, "OWNER");
        UUID workspaceId = workspace.getId();

        mockMvc.perform(post(INTEGRATIONS, workspaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"providerCode\":\"unknown\",\"name\":\"X\",\"config\":{}}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("INTEGRATION_PROVIDER_NOT_FOUND"));

        mockMvc.perform(post(INTEGRATIONS, workspaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"providerCode\":\"google_ads\",\"name\":\"Bad\",\"config\":{}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(post(INTEGRATIONS, workspaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"providerCode\":\"google_ads\",\"name\":\"\",\"config\":{\"customerId\":\"1234567890\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        UUID connectionId = createConnection(owner, workspaceId, "Valid", null);

        mockMvc.perform(post(TRIGGER_SYNC, workspaceId, connectionId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CREDENTIAL_NOT_CONFIGURED"));
        assertEquals(0, count(
                "SELECT COUNT(*) FROM integration_sync_runs WHERE workspace_id = ?",
                workspaceId
        ));

        mockMvc.perform(put(CREDENTIAL, workspaceId, connectionId, "OAUTH_TOKEN")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payload\":{\"unexpected\":\"x\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIAL_PAYLOAD"));

        mockMvc.perform(put(CREDENTIAL, workspaceId, connectionId, "OAUTH_TOKEN")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payload\":{\"accessToken\":\"\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIAL_PAYLOAD"));

        mockMvc.perform(put(CREDENTIAL, workspaceId, connectionId, "OAUTH_TOKEN")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payload\":{}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(put(CREDENTIAL, workspaceId, connectionId, "API_KEY")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payload\":{\"accessToken\":\"x\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(get(INTEGRATIONS, workspaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        assertEquals(0, count(
                "SELECT COUNT(*) FROM integration_credentials WHERE workspace_id = ?",
                workspaceId
        ));
    }

    @Test
    void crossWorkspaceAccessShouldBeNotFound() throws Exception {
        Workspace workspaceA = createWorkspace("tenant-a");
        UserAccount ownerA = createActiveUser("tenant-a-owner");
        createMembership(ownerA, workspaceA, "OWNER");
        Workspace workspaceB = createWorkspace("tenant-b");
        UserAccount ownerB = createActiveUser("tenant-b-owner");
        createMembership(ownerB, workspaceB, "OWNER");

        UUID connectionId = createConnection(ownerA, workspaceA.getId(), "A-conn", null);
        mockMvc.perform(put(CREDENTIAL, workspaceA.getId(), connectionId, "OAUTH_TOKEN")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerA))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payload\":{\"accessToken\":\"token-a\"}}"))
                .andExpect(status().isOk());
        String syncResponse = mockMvc.perform(post(TRIGGER_SYNC, workspaceA.getId(), connectionId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerA)))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        UUID syncRunId = UUID.fromString(JsonPath.read(syncResponse, "$.syncRunId"));

        mockMvc.perform(get(INTEGRATION, workspaceB.getId(), connectionId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("INTEGRATION_CONNECTION_NOT_FOUND"));
        mockMvc.perform(put(CREDENTIAL, workspaceB.getId(), connectionId, "OAUTH_TOKEN")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"payload\":{\"accessToken\":\"token-b\"}}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post(TEST_CONNECTION, workspaceB.getId(), connectionId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB)))
                .andExpect(status().isNotFound());
        mockMvc.perform(post(TRIGGER_SYNC, workspaceB.getId(), connectionId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(SYNC_RUN, workspaceB.getId(), syncRunId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SYNC_RUN_NOT_FOUND"));
        mockMvc.perform(get(CONNECTION_SYNC_RUNS, workspaceB.getId(), connectionId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(INTEGRATIONS, workspaceB.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(ownerB)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
        // The victim tenant's data is untouched.
        assertEquals("ACTIVE", jdbcTemplate.queryForObject(
                "SELECT status FROM integration_connections WHERE id = ?",
                String.class,
                connectionId
        ));
    }

    @Test
    void oauthAndWebhookApisShouldNotBeEnabledInPhaseOne() throws Exception {
        Workspace workspace = createWorkspace("not-enabled");
        UserAccount owner = createActiveUser("not-enabled-owner");
        createMembership(owner, workspace, "OWNER");

        mockMvc.perform(post(BASE + "/webhook-endpoints", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(BASE + "/webhook-endpoints", workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/integrations/oauth/callback")
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("state", "x")
                        .param("code", "y"))
                .andExpect(status().isNotFound());
    }

    private UUID createConnection(
            UserAccount actor,
            UUID workspaceId,
            String name,
            String externalAccountId
    ) throws Exception {
        String response = mockMvc.perform(post(INTEGRATIONS, workspaceId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(actor))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(connectionBody(name, externalAccountId)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.credentialStatus").value("MISSING"))
                .andReturn().getResponse().getContentAsString();
        UUID connectionId = UUID.fromString(JsonPath.read(response, "$.id"));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'INTEGRATION_CONNECTION_CREATED' AND resource_id = ?",
                workspaceId,
                connectionId.toString()
        ));
        return connectionId;
    }

    private String connectionBody(String name, String externalAccountId) {
        String external = externalAccountId == null
                ? ""
                : ",\"externalAccountId\":\"" + externalAccountId + "\"";
        return "{\"providerCode\":\"google_ads\",\"name\":\"" + name + "\""
                + external + "," + VALID_CONFIG + "}";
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
                        "INT " + prefix,
                        prefix + "-" + UUID.randomUUID()
                )
        );
    }

    private UserAccount createActiveUser(String prefix) {
        UserAccount user = new UserAccount(
                prefix + "-" + UUID.randomUUID() + "@example.test",
                "INT " + prefix,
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
                        "affiliateos-integration-http-jwt-"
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
