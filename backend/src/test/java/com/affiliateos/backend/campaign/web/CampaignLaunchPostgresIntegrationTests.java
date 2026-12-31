package com.affiliateos.backend.campaign.web;

import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.domain.Offer;
import com.affiliateos.backend.affiliate.domain.Program;
import com.affiliateos.backend.affiliate.infrastructure.AffiliateNetworkRepository;
import com.affiliateos.backend.affiliate.infrastructure.NetworkAccountRepository;
import com.affiliateos.backend.affiliate.infrastructure.OfferRepository;
import com.affiliateos.backend.affiliate.infrastructure.ProgramRepository;
import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.campaign.domain.Campaign;
import com.affiliateos.backend.campaign.domain.CampaignStatus;
import com.affiliateos.backend.campaign.infrastructure.CampaignRepository;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@AutoConfigureMockMvc
@Testcontainers
class CampaignLaunchPostgresIntegrationTests {

    private static final String TEST_JWT_KEY_ID = "affiliateos-local-2026";
    private static final String BASE = "/api/v1/workspaces/{workspaceId}";
    private static final String ACCOUNTS = BASE + "/traffic-source-accounts";
    private static final String CAMPAIGNS = BASE + "/campaigns";
    private static final String LAUNCH_TASKS = CAMPAIGNS + "/{campaignId}/launch-tasks";
    private static final String MACHINE = "/api/v1/integrations/ads-front/launch-tasks";
    private static final String TOKEN_HEADER = "X-AO-Integration-Token";
    private static final String LANDING = "https://brand.example/landing";
    private static final String RAW_TRACKING = "https://www.bonusarrive.com/link?ad=68953&c=4216&url=";
    private static final String CUSTOMER = "1234567890";
    private static final String TEMPLATE = "https://www.bonusarrive.com/link?ad=68953&c=4216"
            + "&subid={campaignid}_1234567890&sub2id={adgroupid}_{gclid}&url={lpurl}";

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
    private AffiliateNetworkRepository networkRepository;

    @Autowired
    private NetworkAccountRepository networkAccountRepository;

    @Autowired
    private ProgramRepository programRepository;

    @Autowired
    private OfferRepository offerRepository;

    @Autowired
    private CampaignRepository campaignRepository;

    @Test
    void shouldManageTrafficSourceAccountsWithOneTimeTokensAndAudit() throws Exception {
        Workspace workspace = createWorkspace("tsa");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount admin = createActiveUser("admin");
        createMembership(admin, workspace, "ADMIN");
        UserAccount member = createActiveUser("member");
        createMembership(member, workspace, "MEMBER");

        String created = mockMvc.perform(post(ACCOUNTS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"externalAccountId\":\"123-456-7890\",\"name\":\"Main account\","
                                + "\"currency\":\"usd\",\"timezone\":\"Asia/Shanghai\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.trafficSource").value("GOOGLE_ADS"))
                .andExpect(jsonPath("$.externalAccountId").value("1234567890"))
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.tokenVersion").value(1))
                .andExpect(jsonPath("$.adsPushEnabled").value(true))
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        UUID accountId = UUID.fromString(JsonPath.read(created, "$.id"));
        String token1 = JsonPath.read(created, "$.token");
        assertTrue(token1.length() >= 40);
        assertEquals(1, auditCount(workspace.getId(), "TRAFFIC_SOURCE_ACCOUNT_CREATED"));
        assertTrue(lastAuditMetadata(workspace.getId(), "TRAFFIC_SOURCE_ACCOUNT_CREATED").contains("1234567890"));
        assertEquals(CUSTOMER, CUSTOMER);

        mockMvc.perform(get(ACCOUNTS, workspace.getId()).header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(get(ACCOUNTS, workspace.getId()).header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].token").doesNotExist());
        mockMvc.perform(post(ACCOUNTS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"externalAccountId\":\"1234567890\",\"name\":\"Dup\",\"currency\":\"USD\",\"timezone\":\"UTC\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DATA_CONFLICT"));
        String second = mockMvc.perform(post(ACCOUNTS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"externalAccountId\":\"987-654-3210\",\"name\":\"Second account\",\"currency\":\"USD\",\"timezone\":\"UTC\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID secondId = UUID.fromString(JsonPath.read(second, "$.id"));
        assertNotEquals(token1, (String) JsonPath.read(second, "$.token"));
        mockMvc.perform(post(ACCOUNTS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"externalAccountId\":\"111-222-3333\",\"name\":\"Member\",\"currency\":\"USD\",\"timezone\":\"UTC\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        for (String invalid : List.of(
                "{\"externalAccountId\":\"abc-123\",\"name\":\"X\",\"currency\":\"USD\",\"timezone\":\"UTC\"}",
                "{\"externalAccountId\":\"444-555-6666\",\"name\":\"X\",\"currency\":\"US\",\"timezone\":\"UTC\"}",
                "{\"externalAccountId\":\"444-555-6666\",\"name\":\"X\",\"currency\":\"USD\",\"timezone\":\"Not/AZone\"}",
                "{\"externalAccountId\":\"444-555-6666\",\"name\":\" \",\"currency\":\"USD\",\"timezone\":\"UTC\"}")) {
            mockMvc.perform(post(ACCOUNTS, workspace.getId())
                            .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(invalid))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        mockMvc.perform(post(ACCOUNTS + "/{id}/rotate-token", workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden());
        String rotated = mockMvc.perform(post(ACCOUNTS + "/{id}/rotate-token", workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenVersion").value(2))
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        String token1Rotated = JsonPath.read(rotated, "$.token");
        assertNotEquals(token1, token1Rotated);
        assertEquals(1, auditCount(workspace.getId(), "TRAFFIC_SOURCE_ACCOUNT_TOKEN_ROTATED"));

        mockMvc.perform(post(ACCOUNTS + "/{id}/revoke", workspace.getId(), secondId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REVOKED"))
                .andExpect(jsonPath("$.token").doesNotExist());
        mockMvc.perform(post(ACCOUNTS + "/{id}/revoke", workspace.getId(), secondId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk());
        assertEquals(1, auditCount(workspace.getId(), "TRAFFIC_SOURCE_ACCOUNT_REVOKED"));
        mockMvc.perform(post(ACCOUNTS + "/{id}/rotate-token", workspace.getId(), secondId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_TRAFFIC_SOURCE_ACCOUNT_STATE"));
        mockMvc.perform(post(ACCOUNTS + "/{id}/revoke", workspace.getId(), UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRAFFIC_SOURCE_ACCOUNT_NOT_FOUND"));

        // machine auth: old token invalid after rotation, revoked token invalid, missing token 401
        mockMvc.perform(get(MACHINE).header(TOKEN_HEADER, token1))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mockMvc.perform(get(MACHINE).header(TOKEN_HEADER, token1Rotated))
                .andExpect(status().isOk());
        mockMvc.perform(get(MACHINE).header(TOKEN_HEADER, (String) JsonPath.read(second, "$.token")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(MACHINE))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRunAdsFrontLaunchFlowWithCallbackIdempotencyRetryAndIsolation() throws Exception {
        Workspace workspace = createWorkspace("launch");
        UserAccount owner = createActiveUser("owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount member = createActiveUser("member");
        createMembership(member, workspace, "MEMBER");
        Offer offer = fixtureOffer(workspace);
        String account = createAccount(owner, workspace, "123-456-7890");
        UUID accountId = UUID.fromString(JsonPath.read(account, "$.id"));
        String token = JsonPath.read(account, "$.token");

        String campaignResponse = mockMvc.perform(post(CAMPAIGNS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offerId\":\"" + offer.getId() + "\",\"name\":\"Brand US\",\"country\":\"US\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID campaignId = UUID.fromString(JsonPath.read(campaignResponse, "$.id"));
        UUID adGroupId = UUID.fromString(JsonPath.read(campaignResponse, "$.adGroups[0].id"));

        String taskResponse = mockMvc.perform(post(LAUNCH_TASKS, workspace.getId(), campaignId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"CREATE_CAMPAIGN\",\"trafficSourceAccountId\":\"" + accountId + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("QUEUED"))
                .andExpect(jsonPath("$.action").value("CREATE_CAMPAIGN"))
                .andExpect(jsonPath("$.attempt").value(0))
                .andExpect(jsonPath("$.approvalId").doesNotExist())
                .andExpect(jsonPath("$.decisionId").doesNotExist())
                .andExpect(jsonPath("$.payload.customerId").value("1234567890"))
                .andExpect(jsonPath("$.payload.finalUrl").value(LANDING))
                .andExpect(jsonPath("$.payload.trackingTemplate").value(TEMPLATE))
                .andExpect(jsonPath("$.payload.attributionParams.subid").value("{campaignid}_1234567890"))
                .andExpect(jsonPath("$.payload.attributionParams.sub2id").value("{adgroupid}_{gclid}"))
                .andExpect(jsonPath("$.payload.adGroups[0].adGroupId").value(adGroupId.toString()))
                .andReturn().getResponse().getContentAsString();
        UUID taskId = UUID.fromString(JsonPath.read(taskResponse, "$.id"));
        String digest = JsonPath.read(taskResponse, "$.payloadDigest");
        assertEquals(64, digest.length());
        assertFalse(((String) JsonPath.read(taskResponse, "$.payload.trackingTemplate")).contains("{customerId}"));
        assertEquals(1, auditCount(workspace.getId(), "CAMPAIGN_LAUNCH_TASK_CREATED"));

        mockMvc.perform(post(LAUNCH_TASKS, workspace.getId(), campaignId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"CREATE_CAMPAIGN\",\"trafficSourceAccountId\":\"" + accountId + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DATA_CONFLICT"));
        mockMvc.perform(post(LAUNCH_TASKS, workspace.getId(), campaignId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"CREATE_CAMPAIGN\",\"trafficSourceAccountId\":\"" + accountId + "\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(LAUNCH_TASKS, workspace.getId(), campaignId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"PAUSE\",\"trafficSourceAccountId\":\"" + accountId + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        // machine list + claim
        mockMvc.perform(get(MACHINE + "?status=QUEUED").header(TOKEN_HEADER, token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(taskId.toString()));
        mockMvc.perform(get(MACHINE + "?status=QUEUED&campaignId=" + UUID.randomUUID()).header(TOKEN_HEADER, token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        String claimed = mockMvc.perform(post(MACHINE + "/{taskId}/claim", taskId).header(TOKEN_HEADER, token))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.claimToken").isNotEmpty())
                .andExpect(jsonPath("$.attempt").value(1))
                .andExpect(jsonPath("$.leaseUntil").exists())
                .andExpect(jsonPath("$.payload.customerId").value("1234567890"))
                .andReturn().getResponse().getContentAsString();
        String claimToken = JsonPath.read(claimed, "$.claimToken");
        mockMvc.perform(post(MACHINE + "/{taskId}/claim", taskId).header(TOKEN_HEADER, token))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_LAUNCH_TASK_STATE"));

        String bodyBase = "\"success\":true,\"externalAccountId\":\"1234567890\",\"externalCampaignId\":\"111\","
                + "\"externalAdGroups\":[{\"adGroupId\":\"" + adGroupId + "\",\"externalAdGroupId\":\"222\"}],"
                + "\"externalAds\":[],\"finalUrl\":\"" + LANDING + "\"";
        // wrong claim token
        mockMvc.perform(post(MACHINE + "/{taskId}/results", taskId).header(TOKEN_HEADER, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"claimToken\":\"wrong-token\"," + bodyBase
                                + ",\"trackingTemplate\":\"" + TEMPLATE + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_LAUNCH_TASK_STATE"));
        // R3-01-A: literal {customerId} in rendered template rejected
        mockMvc.perform(post(MACHINE + "/{taskId}/results", taskId).header(TOKEN_HEADER, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"claimToken\":\"" + claimToken + "\"," + bodyBase
                                + ",\"trackingTemplate\":\"https://www.bonusarrive.com/link?ad=68953&c=4216"
                                + "&subid={campaignid}_{customerId}&sub2id={adgroupid}_{gclid}&url={lpurl}\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(post(MACHINE + "/{taskId}/results", taskId).header(TOKEN_HEADER, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"claimToken\":\"" + claimToken + "\"," + bodyBase
                                + ",\"trackingTemplate\":\"" + TEMPLATE.replace(CUSTOMER, "9999999999") + "\"}"))
                .andExpect(status().isBadRequest());
        assertEquals("DRAFT", stringQuery("SELECT status FROM campaigns WHERE id = ?", campaignId));
        assertEquals(0, count("SELECT COUNT(*) FROM launch_task_results WHERE task_id = ?", taskId));

        // successful callback
        mockMvc.perform(post(MACHINE + "/{taskId}/results", taskId).header(TOKEN_HEADER, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"claimToken\":\"" + claimToken + "\"," + bodyBase
                                + ",\"trackingTemplate\":\"" + TEMPLATE + "\","
                                + "\"requestSummary\":{\"action\":\"CREATE_CAMPAIGN\"},"
                                + "\"responseSummary\":{\"googleAdsCampaignId\":\"111\"},"
                                + "\"httpStatus\":200,\"rawHash\":\"" + "f".repeat(64) + "\","
                                + "\"startedAt\":\"2026-01-01T00:00:00Z\",\"finishedAt\":\"2026-01-01T00:00:02Z\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.attempt").value(1))
                .andExpect(jsonPath("$.errorCode").doesNotExist());
        assertEquals("ACTIVE", stringQuery("SELECT status FROM campaigns WHERE id = ?", campaignId));
        assertEquals("ACTIVE", stringQuery("SELECT status FROM ad_groups WHERE id = ?", adGroupId));
        assertEquals(2, count("SELECT COUNT(*) FROM campaign_ad_mappings WHERE campaign_id = ?", campaignId));
        assertEquals(1, count("SELECT COUNT(*) FROM campaign_ad_mappings WHERE campaign_id = ? "
                + "AND external_adgroup_id = '222' AND external_campaign_id = '111'", campaignId));
        assertEquals(1, count("SELECT COUNT(*) FROM launch_task_results WHERE task_id = ?", taskId));
        assertEquals(TEMPLATE, stringQuery(
                "SELECT tracking_template FROM launch_task_results WHERE task_id = ?", taskId));
        assertEquals(1, auditCount(workspace.getId(), "CAMPAIGN_GOOGLE_ADS_REGISTERED"));
        String registeredMeta = lastAuditMetadata(workspace.getId(), "CAMPAIGN_GOOGLE_ADS_REGISTERED");
        assertTrue(registeredMeta.contains("1234567890"));
        assertTrue(registeredMeta.contains("111"));
        assertTrue(registeredMeta.contains("adGroupCount"));
        mockMvc.perform(get(CAMPAIGNS + "/{id}", workspace.getId(), campaignId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.campaign.status").value("ACTIVE"))
                .andExpect(jsonPath("$.mappings.length()").value(2));
        // duplicate callback after terminal -> 409, no duplicate result/mapping
        mockMvc.perform(post(MACHINE + "/{taskId}/results", taskId).header(TOKEN_HEADER, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"claimToken\":\"" + claimToken + "\"," + bodyBase
                                + ",\"trackingTemplate\":\"" + TEMPLATE + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_LAUNCH_TASK_STATE"));
        assertEquals(1, count("SELECT COUNT(*) FROM launch_task_results WHERE task_id = ?", taskId));
        assertEquals(2, count("SELECT COUNT(*) FROM campaign_ad_mappings WHERE campaign_id = ?", campaignId));
        // identical replay after terminal success -> 200 idempotent no-op (no new result/mapping/audit)
        String replayPayload = "{\"claimToken\":\"" + claimToken + "\"," + bodyBase
                + ",\"trackingTemplate\":\"" + TEMPLATE + "\","
                + "\"requestSummary\":{\"action\":\"CREATE_CAMPAIGN\"},"
                + "\"responseSummary\":{\"googleAdsCampaignId\":\"111\"},"
                + "\"httpStatus\":200,\"rawHash\":\"" + "f".repeat(64) + "\","
                + "\"startedAt\":\"2026-01-01T00:00:00Z\",\"finishedAt\":\"2026-01-01T00:00:02Z\"}";
        mockMvc.perform(post(MACHINE + "/{taskId}/results", taskId).header(TOKEN_HEADER, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(replayPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.attempt").value(1));
        assertEquals(1, count("SELECT COUNT(*) FROM launch_task_results WHERE task_id = ?", taskId));
        assertEquals(2, count("SELECT COUNT(*) FROM campaign_ad_mappings WHERE campaign_id = ?", campaignId));
        assertEquals(1, auditCount(workspace.getId(), "CAMPAIGN_GOOGLE_ADS_REGISTERED"));

        // expired claim can be reclaimed with a rotated token; old token is rejected
        String secondCampaign = createCampaign(owner, workspace, offer);
        UUID secondCampaignId = UUID.fromString(JsonPath.read(secondCampaign, "$.id"));
        UUID secondGroupId = UUID.fromString(JsonPath.read(secondCampaign, "$.adGroups[0].id"));
        UUID secondTaskId = createTask(owner, workspace, secondCampaignId, accountId);
        String firstClaim = JsonPath.read(mockMvc.perform(post(MACHINE + "/{taskId}/claim", secondTaskId)
                        .header(TOKEN_HEADER, token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.claimToken");
        jdbcTemplate.update("UPDATE launch_tasks SET lease_until = now() - interval '1 minute' WHERE id = ?", secondTaskId);
        String secondClaim = JsonPath.read(mockMvc.perform(post(MACHINE + "/{taskId}/claim", secondTaskId)
                        .header(TOKEN_HEADER, token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt").value(2))
                .andReturn().getResponse().getContentAsString(), "$.claimToken");
        assertNotEquals(firstClaim, secondClaim);
        String secondBody = "{\"success\":true,\"externalAccountId\":\"1234567890\",\"externalCampaignId\":\"112\","
                + "\"externalAdGroups\":[{\"adGroupId\":\"" + secondGroupId + "\",\"externalAdGroupId\":\"223\"}],"
                + "\"externalAds\":[],\"finalUrl\":\"" + LANDING + "\",\"trackingTemplate\":\"" + TEMPLATE + "\"}";
        mockMvc.perform(post(MACHINE + "/{taskId}/results", secondTaskId).header(TOKEN_HEADER, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"claimToken\":\"" + firstClaim + "\"," + secondBody.substring(1)))
                .andExpect(status().isConflict());
        mockMvc.perform(post(MACHINE + "/{taskId}/results", secondTaskId).header(TOKEN_HEADER, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"claimToken\":\"" + secondClaim + "\"," + secondBody.substring(1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.attempt").value(2));

        // failure retry -> non-retryable FAILED (same row attempts, one immutable result)
        String thirdCampaign = createCampaign(owner, workspace, offer);
        UUID thirdCampaignId = UUID.fromString(JsonPath.read(thirdCampaign, "$.id"));
        UUID thirdTaskId = createTask(owner, workspace, thirdCampaignId, accountId);
        String thirdClaim = JsonPath.read(mockMvc.perform(post(MACHINE + "/{taskId}/claim", thirdTaskId)
                        .header(TOKEN_HEADER, token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.claimToken");
        mockMvc.perform(post(MACHINE + "/{taskId}/results", thirdTaskId).header(TOKEN_HEADER, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"claimToken\":\"" + thirdClaim + "\",\"success\":false,"
                                + "\"errorCategory\":\"PROVIDER_ERROR\",\"errorCode\":\"PROVIDER_ERROR\","
                                + "\"errorSummary\":\"provider 500\",\"httpStatus\":502}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("QUEUED"))
                .andExpect(jsonPath("$.attempt").value(1));
        assertEquals(0, count("SELECT COUNT(*) FROM launch_task_results WHERE task_id = ?", thirdTaskId));
        String thirdClaim2 = JsonPath.read(mockMvc.perform(post(MACHINE + "/{taskId}/claim", thirdTaskId)
                        .header(TOKEN_HEADER, token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt").value(2))
                .andReturn().getResponse().getContentAsString(), "$.claimToken");
        mockMvc.perform(post(MACHINE + "/{taskId}/results", thirdTaskId).header(TOKEN_HEADER, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"claimToken\":\"" + thirdClaim2 + "\",\"success\":false,"
                                + "\"errorCategory\":\"VALIDATION_ERROR\",\"errorCode\":\"VALIDATION_ERROR\","
                                + "\"errorSummary\":\"bad payload\",\"httpStatus\":400}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.attempt").value(2));
        assertEquals(1, count("SELECT COUNT(*) FROM launch_task_results WHERE task_id = ?", thirdTaskId));
        assertEquals("VALIDATION_ERROR", stringQuery(
                "SELECT error_category FROM launch_task_results WHERE task_id = ?", thirdTaskId));
        assertEquals("DRAFT", stringQuery("SELECT status FROM campaigns WHERE id = ?", thirdCampaignId));

        // exhausted retries -> DEAD
        String fourthCampaign = createCampaign(owner, workspace, offer);
        UUID fourthCampaignId = UUID.fromString(JsonPath.read(fourthCampaign, "$.id"));
        UUID fourthTaskId = createTask(owner, workspace, fourthCampaignId, accountId);
        for (int attempt = 1; attempt <= 3; attempt++) {
            String claim = JsonPath.read(mockMvc.perform(post(MACHINE + "/{taskId}/claim", fourthTaskId)
                            .header(TOKEN_HEADER, token))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.claimToken");
            mockMvc.perform(post(MACHINE + "/{taskId}/results", fourthTaskId).header(TOKEN_HEADER, token)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"claimToken\":\"" + claim + "\",\"success\":false,"
                                    + "\"errorCategory\":\"TRANSIENT_FAILURE\",\"errorCode\":\"TRANSIENT_FAILURE\","
                                    + "\"errorSummary\":\"network\",\"httpStatus\":503}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.attempt").value(attempt))
                    .andExpect(jsonPath("$.status").value(attempt < 3 ? "QUEUED" : "DEAD"));
        }
        assertEquals(1, count("SELECT COUNT(*) FROM launch_task_results WHERE task_id = ?", fourthTaskId));
        mockMvc.perform(post(MACHINE + "/{taskId}/claim", fourthTaskId).header(TOKEN_HEADER, token))
                .andExpect(status().isConflict());

        // mapping conflict: external campaign 111 already mapped to the first campaign
        String fifthCampaign = createCampaign(owner, workspace, offer);
        UUID fifthCampaignId = UUID.fromString(JsonPath.read(fifthCampaign, "$.id"));
        UUID fifthGroupId = UUID.fromString(JsonPath.read(fifthCampaign, "$.adGroups[0].id"));
        UUID fifthTaskId = createTask(owner, workspace, fifthCampaignId, accountId);
        String fifthClaim = JsonPath.read(mockMvc.perform(post(MACHINE + "/{taskId}/claim", fifthTaskId)
                        .header(TOKEN_HEADER, token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.claimToken");
        mockMvc.perform(post(MACHINE + "/{taskId}/results", fifthTaskId).header(TOKEN_HEADER, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"claimToken\":\"" + fifthClaim + "\",\"success\":true,"
                                + "\"externalAccountId\":\"1234567890\",\"externalCampaignId\":\"111\","
                                + "\"externalAdGroups\":[{\"adGroupId\":\"" + fifthGroupId
                                + "\",\"externalAdGroupId\":\"999\"}],\"externalAds\":[],"
                                + "\"finalUrl\":\"" + LANDING + "\",\"trackingTemplate\":\"" + TEMPLATE + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CAMPAIGN_MAPPING_CONFLICT"));
        assertEquals("DRAFT", stringQuery("SELECT status FROM campaigns WHERE id = ?", fifthCampaignId));
        assertEquals(0, count("SELECT COUNT(*) FROM launch_task_results WHERE task_id = ?", fifthTaskId));

        // P1-1: lease expiry after MAX_ATTEMPTS=3 marks the task DEAD (no attempt 4)
        String sixth = createCampaign(owner, workspace, offer);
        UUID sixthCampaignId = UUID.fromString(JsonPath.read(sixth, "$.id"));
        UUID sixthTaskId = createTask(owner, workspace, sixthCampaignId, accountId);
        for (int attempt = 1; attempt <= 3; attempt++) {
            mockMvc.perform(post(MACHINE + "/{taskId}/claim", sixthTaskId).header(TOKEN_HEADER, token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.attempt").value(attempt));
            jdbcTemplate.update("UPDATE launch_tasks SET lease_until = now() - interval '1 minute' WHERE id = ?",
                    sixthTaskId);
        }
        mockMvc.perform(post(MACHINE + "/{taskId}/claim", sixthTaskId).header(TOKEN_HEADER, token))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_LAUNCH_TASK_STATE"));
        assertEquals("DEAD", stringQuery("SELECT status FROM launch_tasks WHERE id = ?", sixthTaskId));
        assertEquals(1, count("SELECT COUNT(*) FROM launch_task_results WHERE task_id = ?", sixthTaskId));
        assertEquals(3, jdbcTemplate.queryForObject(
                "SELECT attempt FROM launch_tasks WHERE id = ?", Integer.class, sixthTaskId));
        mockMvc.perform(post(MACHINE + "/{taskId}/claim", sixthTaskId).header(TOKEN_HEADER, token))
                .andExpect(status().isConflict());
        assertEquals("DEAD", stringQuery("SELECT status FROM launch_tasks WHERE id = ?", sixthTaskId));
        assertEquals(1, count("SELECT COUNT(*) FROM launch_task_results WHERE task_id = ?", sixthTaskId));

        // cross-workspace isolation for machine API
        Workspace otherWorkspace = createWorkspace("launch-other");
        UserAccount otherOwner = createActiveUser("other-owner");
        createMembership(otherOwner, otherWorkspace, "OWNER");
        String otherAccount = createAccount(otherOwner, otherWorkspace, "555-666-7777");
        String otherToken = JsonPath.read(otherAccount, "$.token");
        mockMvc.perform(get(MACHINE).header(TOKEN_HEADER, otherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(post(MACHINE + "/{taskId}/claim", fifthTaskId).header(TOKEN_HEADER, otherToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("LAUNCH_TASK_NOT_FOUND"));
        mockMvc.perform(post(MACHINE + "/{taskId}/results", fifthTaskId).header(TOKEN_HEADER, otherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"claimToken\":\"x\",\"success\":false}"))
                .andExpect(status().isNotFound());
        // campaign ACTIVE cannot create a new launch task
        mockMvc.perform(post(LAUNCH_TASKS, workspace.getId(), campaignId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"CREATE_CAMPAIGN\",\"trafficSourceAccountId\":\"" + accountId + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_CAMPAIGN_STATE"));
    }

    private String createAccount(UserAccount owner, Workspace workspace, String customerId) throws Exception {
        String response = mockMvc.perform(post(ACCOUNTS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"externalAccountId\":\"" + customerId + "\",\"name\":\"Account " + customerId
                                + "\",\"currency\":\"USD\",\"timezone\":\"Asia/Shanghai\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return response;
    }

    private String createCampaign(UserAccount owner, Workspace workspace, Offer offer) throws Exception {
        return mockMvc.perform(post(CAMPAIGNS, workspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"offerId\":\"" + offer.getId() + "\",\"name\":\"Brand " + UUID.randomUUID()
                                + "\",\"country\":\"US\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
    }

    private UUID createTask(UserAccount owner, Workspace workspace, UUID campaignId, UUID accountId) throws Exception {
        String response = mockMvc.perform(post(LAUNCH_TASKS, workspace.getId(), campaignId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"CREATE_CAMPAIGN\",\"trafficSourceAccountId\":\"" + accountId + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(response, "$.id"));
    }

    private Offer fixtureOffer(Workspace workspace) {
        UUID networkId = networkRepository.findByCode("bonusarrive").orElseThrow().getId();
        NetworkAccount account = networkAccountRepository.saveAndFlush(NetworkAccount.create(
                workspace.getId(), networkId, "Account " + UUID.randomUUID(),
                "publisher-" + UUID.randomUUID().toString().substring(0, 8),
                "bonusarrive", "v1", null));
        Program program = programRepository.saveAndFlush(Program.create(
                workspace.getId(), account.getId(), null, "Program " + UUID.randomUUID(), null, null, null, null, null));
        Offer offer = offerRepository.saveAndFlush(Offer.create(
                workspace.getId(), program.getId(), null, "Brand offer", "desc",
                LANDING, RAW_TRACKING, null, List.of("US"), null, "USD", null, null, null));
        offer.changeExternalOfferId("ext-" + offer.getId());
        return offerRepository.saveAndFlush(offer);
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
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).type("JWT").keyId(TEST_JWT_KEY_ID).build();
        return "Bearer " + jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    private Workspace createWorkspace(String prefix) {
        return workspaceRepository.saveAndFlush(
                new Workspace("HTTP " + prefix, prefix + "-" + UUID.randomUUID()));
    }

    private UserAccount createActiveUser(String prefix) {
        UserAccount user = new UserAccount(prefix + "-" + UUID.randomUUID() + "@example.test",
                "HTTP " + prefix, passwordEncoder.encode("Test-Password-123!"));
        user.markEmailVerified();
        return userAccountRepository.saveAndFlush(user);
    }

    private WorkspaceMembership createMembership(UserAccount user, Workspace workspace, String roleCode) {
        Role role = roleRepository.findByCode(roleCode).orElseThrow();
        WorkspaceMembership membership = new WorkspaceMembership(workspace, user);
        membership.assignRole(role);
        return membershipRepository.saveAndFlush(membership);
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private String stringQuery(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, String.class, args);
    }

    private int auditCount(UUID workspaceId, String action) {
        return count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = ?", workspaceId, action);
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
                Path directory = Files.createTempDirectory("affiliateos-campaign-launch-jwt-");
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
