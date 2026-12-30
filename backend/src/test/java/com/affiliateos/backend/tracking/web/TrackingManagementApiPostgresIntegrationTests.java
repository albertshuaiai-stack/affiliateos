package com.affiliateos.backend.tracking.web;

import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.domain.Offer;
import com.affiliateos.backend.affiliate.domain.Program;
import com.affiliateos.backend.affiliate.infrastructure.AffiliateNetworkRepository;
import com.affiliateos.backend.affiliate.infrastructure.NetworkAccountRepository;
import com.affiliateos.backend.affiliate.infrastructure.OfferRepository;
import com.affiliateos.backend.affiliate.infrastructure.ProgramRepository;
import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.campaign.domain.AdGroup;
import com.affiliateos.backend.campaign.domain.Campaign;
import com.affiliateos.backend.campaign.domain.CampaignAdMapping;
import com.affiliateos.backend.campaign.domain.TargetType;
import com.affiliateos.backend.campaign.domain.TrafficSourceAccount;
import com.affiliateos.backend.campaign.infrastructure.AdGroupRepository;
import com.affiliateos.backend.campaign.infrastructure.CampaignAdMappingRepository;
import com.affiliateos.backend.campaign.infrastructure.CampaignRepository;
import com.affiliateos.backend.campaign.infrastructure.TrafficSourceAccountRepository;
import com.affiliateos.backend.campaign.infrastructure.TrafficSourceRepository;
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
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 4.6.4 HTTP + PostgreSQL: webhook token management, conversions queries, rematch. */
@SpringBootTest(properties = "management.health.redis.enabled=false")
@AutoConfigureMockMvc
@Testcontainers
class TrackingManagementApiPostgresIntegrationTests {

    private static final String TEST_JWT_KEY_ID = "affiliateos-local-2026";
    private static final String WS = "/api/v1/workspaces/{ws}";
    private static final String TOKEN_PATH = WS + "/network-accounts/{accountId}/webhook-token";
    private static final String POSTBACK = "/api/v1/webhooks/affiliate/bonusarrive/{token}";
    private static final String CUSTOMER = "1234567890";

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
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private UserAccountRepository userAccountRepository;

    @Autowired
    private WorkspaceMembershipRepository membershipRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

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

    @Autowired
    private AdGroupRepository adGroupRepository;

    @Autowired
    private CampaignAdMappingRepository mappingRepository;

    @Autowired
    private TrafficSourceRepository trafficSourceRepository;

    @Autowired
    private TrafficSourceAccountRepository trafficSourceAccountRepository;

    private record Fixture(Workspace workspace, UserAccount owner, UserAccount member, UUID networkAccountId,
                           UUID campaignId, UUID adGroupId) {
    }

    private Fixture setup(String prefix) {
        Workspace workspace = workspaceRepository.saveAndFlush(new Workspace("Track " + prefix, "trk-" + UUID.randomUUID()));
        UserAccount owner = user("owner-" + prefix);
        membership(owner, workspace, "OWNER");
        UserAccount member = user("member-" + prefix);
        membership(member, workspace, "MEMBER");
        UUID networkId = networkRepository.findByCode("bonusarrive").orElseThrow().getId();
        NetworkAccount account = networkAccountRepository.saveAndFlush(NetworkAccount.create(
                workspace.getId(), networkId, "Network account " + UUID.randomUUID(),
                "publisher-" + UUID.randomUUID().toString().substring(0, 8), "bonusarrive", "v1", null));
        trafficSourceAccountRepository.saveAndFlush(TrafficSourceAccount.create(
                workspace.getId(), "GOOGLE_ADS", CUSTOMER, "Main", "USD", "Asia/Shanghai", null, null));
        MappingIds ids = mapping(workspace, account.getId(), CUSTOMER, "111", "222", "A");
        return new Fixture(workspace, owner, member, account.getId(), ids.campaignId(), ids.adGroupId());
    }

    private record MappingIds(UUID campaignId, UUID adGroupId) {
    }

    private MappingIds mapping(Workspace workspace, UUID networkAccountId, String customer, String extCampaign,
                               String extAdGroup, String code) {
        Program program = programRepository.saveAndFlush(Program.create(
                workspace.getId(), networkAccountId, null, "Program " + UUID.randomUUID(), null, null, null, null, null));
        Offer offer = offerRepository.saveAndFlush(Offer.create(
                workspace.getId(), program.getId(), null, "Offer " + code, null, "https://brand.example/landing",
                "https://www.bonusarrive.com/link?ad=1&c=2&url=", null, List.of("US"), null, "USD", null, null, null));
        UUID trafficSourceId = trafficSourceRepository.findByCode("GOOGLE_ADS").orElseThrow().getId();
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        Campaign campaign = campaignRepository.saveAndFlush(Campaign.create(
                workspace.getId(), trafficSourceId, offer.getId(), "Campaign " + code + " " + suffix, "mc-" + suffix,
                null, "US", null, null, null, TargetType.NONE, null, null, null, null, null, null));
        AdGroup group = adGroupRepository.saveAndFlush(AdGroup.create(workspace.getId(), campaign.getId(), "Main"));
        mappingRepository.saveAndFlush(CampaignAdMapping.create(
                workspace.getId(), "GOOGLE_ADS", customer, extCampaign, extAdGroup, "", campaign.getId(),
                group.getId(), null, offer.getId(), "US"));
        return new MappingIds(campaign.getId(), group.getId());
    }

    private String createToken(Workspace workspace, UserAccount owner, UUID accountId) throws Exception {
        String response = mockMvc.perform(post(TOKEN_PATH, workspace.getId(), accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.token");
    }

    private void postback(String token, String orderId, String status, String subid, String sub2id,
                          String conversionTime) throws Exception {
        StringBuilder body = new StringBuilder("{\"order_id\":\"").append(orderId)
                .append("\",\"status\":\"").append(status).append("\"");
        if (subid != null) {
            body.append(",\"subid\":\"").append(subid).append("\"");
        }
        if (sub2id != null) {
            body.append(",\"sub2id\":\"").append(sub2id).append("\"");
        }
        if (conversionTime != null) {
            body.append(",\"conversion_time\":\"").append(conversionTime).append("\"");
        }
        body.append(",\"amount\":\"120.00\",\"currency\":\"USD\",\"commission\":\"9.60\",\"commission_currency\":\"USD\"}");
        mockMvc.perform(post(POSTBACK, token).contentType(MediaType.APPLICATION_JSON).content(body.toString()))
                .andExpect(status().isOk());
    }

    @Test
    void shouldManageWebhookTokensWithOneTimeTokenAuditAndRevocation() throws Exception {
        Fixture fixture = setup("tok");
        UUID ws = fixture.workspace().getId();
        UUID accountId = fixture.networkAccountId();

        mockMvc.perform(post(TOKEN_PATH, ws, accountId).header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.member())))
                .andExpect(status().isForbidden());
        String created = mockMvc.perform(post(TOKEN_PATH, ws, accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner())))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.networkCode").value("bonusarrive"))
                .andExpect(jsonPath("$.tokenVersion").value(1))
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        String token1 = JsonPath.read(created, "$.token");
        assertEquals("/api/v1/webhooks/affiliate/bonusarrive/" + token1, JsonPath.read(created, "$.webhookPath"));
        assertEquals(1, audit(ws, "TRACKING_WEBHOOK_TOKEN_CREATED"));
        String metadata = stringQuery("SELECT metadata::text FROM audit_logs WHERE workspace_id = ? AND action = 'TRACKING_WEBHOOK_TOKEN_CREATED'", ws);
        assertFalse(metadata.contains(token1));
        assertTrue(metadata.contains("tokenVersion"));
        assertTrue(metadata.contains("networkCode"));

        String rotated = mockMvc.perform(post(TOKEN_PATH, ws, accountId)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenVersion").value(2))
                .andReturn().getResponse().getContentAsString();
        String token2 = JsonPath.read(rotated, "$.token");
        assertNotEquals(token1, token2);
        assertEquals(1, audit(ws, "TRACKING_WEBHOOK_TOKEN_ROTATED"));
        // old token invalid immediately
        mockMvc.perform(post(POSTBACK, token1).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"order_id\":\"T1\",\"status\":\"pending\"}"))
                .andExpect(status().isUnauthorized());
        // new token works
        postback(token2, "T2", "pending", "111_" + CUSTOMER, "222_Cj0_x", null);
        assertEquals(1, count("SELECT COUNT(*) FROM conversions WHERE workspace_id = ? AND external_conversion_id = 'T2'", ws));

        mockMvc.perform(delete(TOKEN_PATH, ws, accountId).header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.member())))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete(TOKEN_PATH, ws, accountId).header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner())))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Cache-Control", "no-store"));
        assertEquals(1, audit(ws, "TRACKING_WEBHOOK_TOKEN_REVOKED"));
        // revoked -> inbound 401; hash retained; idempotent revoke; rotation rejected
        mockMvc.perform(post(POSTBACK, token2).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"order_id\":\"T3\",\"status\":\"pending\"}"))
                .andExpect(status().isUnauthorized());
        assertEquals(1, count("SELECT COUNT(*) FROM network_account_webhooks WHERE account_id = ? AND status = 'REVOKED' AND token_hash IS NOT NULL", accountId));
        mockMvc.perform(delete(TOKEN_PATH, ws, accountId).header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner())))
                .andExpect(status().isNoContent());
        assertEquals(1, audit(ws, "TRACKING_WEBHOOK_TOKEN_REVOKED"));
        mockMvc.perform(post(TOKEN_PATH, ws, accountId).header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_WEBHOOK_TOKEN_STATE"));
        mockMvc.perform(post(TOKEN_PATH, ws, UUID.randomUUID()).header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NETWORK_ACCOUNT_NOT_FOUND"));
        // account without token -> DELETE 404
        NetworkAccount noToken = networkAccountRepository.saveAndFlush(NetworkAccount.create(
                ws, networkRepository.findByCode("bonusarrive").orElseThrow().getId(), "No token",
                "publisher-" + UUID.randomUUID().toString().substring(0, 8), "bonusarrive", "v1", null));
        mockMvc.perform(delete(TOKEN_PATH, ws, noToken.getId()).header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("WEBHOOK_TOKEN_NOT_FOUND"));
    }

    @Test
    void shouldQueryConversionsDetailsHistoryAndRematchWithVersioning() throws Exception {
        Fixture fixture = setup("conv");
        UUID ws = fixture.workspace().getId();
        String token = createToken(fixture.workspace(), fixture.owner(), fixture.networkAccountId());
        LocalDate day = LocalDate.now(ZoneId.of("Asia/Shanghai")).minusDays(1);
        postback(token, "C1", "pending", "111_" + CUSTOMER, "222_Cj0_x", day + "T04:00:00Z");
        postback(token, "C1", "approved", "111_" + CUSTOMER, "222_Cj0_x", day + "T04:00:00Z");
        postback(token, "C3", "approved", "111_" + CUSTOMER, "222_Cj0_x", day + "T05:00:00Z");
        postback(token, "C2", "pending", "111", "222_Cj0_x", day + "T06:00:00Z");
        // customer exists but campaign 777 has no mapping yet
        postback(token, "C4", "pending", "777_" + CUSTOMER, "555_Cj0_x", day + "T07:00:00Z");

        // member has no tracking:read; owner can list/filter
        mockMvc.perform(get(WS + "/conversions", ws).header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.member())))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(WS + "/conversions", ws).header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner())))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.content.length()").value(4));
        mockMvc.perform(get(WS + "/conversions?status=APPROVED", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(get(WS + "/conversions?matchStatus=UNMATCHED", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(get(WS + "/conversions?campaignId=" + fixture.campaignId(), ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].campaignLocalDate").value(day.toString()));
        mockMvc.perform(get(WS + "/conversions?dateFrom=" + day + "&dateTo=" + day, ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(get(WS + "/conversions?isTest=true", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get(WS + "/conversions?page=0&size=2", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.totalPages").value(2));
        mockMvc.perform(get(WS + "/conversions?status=BOGUS", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(WS + "/conversions?size=0", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner())))
                .andExpect(status().isBadRequest());

        UUID c1 = UUID.fromString(stringQuery("SELECT id::text FROM conversions WHERE workspace_id = ? AND external_conversion_id = 'C1'", ws));
        mockMvc.perform(get(WS + "/conversions/{id}", ws, c1).header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversion.status").value("APPROVED"))
                .andExpect(jsonPath("$.conversion.matchStatus").value("MATCHED"))
                .andExpect(jsonPath("$.conversion.attributionLevel").value("CLICK"))
                .andExpect(jsonPath("$.conversion.campaignLocalDate").value(day.toString()))
                .andExpect(jsonPath("$.currentAttribution.attributionVersion").value(1))
                .andExpect(jsonPath("$.currentAttribution.ruleVersion").value("R3-01-v1"))
                .andExpect(jsonPath("$.currentAttribution.attributionStatus").value("ATTRIBUTED"))
                .andExpect(jsonPath("$.statusHistory.length()").value(2));
        mockMvc.perform(get(WS + "/conversions/{id}/status-history", ws, c1)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[1].toStatus").value("APPROVED"));
        mockMvc.perform(get(WS + "/conversions/{id}", ws, c1).header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.member())))
                .andExpect(status().isForbidden());

        // cross-workspace: 404 for detail/history/rematch ids
        Fixture other = setup("other");
        mockMvc.perform(get(WS + "/conversions/{id}", other.workspace().getId(), c1)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(other.owner())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONVERSION_NOT_FOUND"));
        mockMvc.perform(get(WS + "/conversions/{id}/status-history", other.workspace().getId(), c1)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(other.owner())))
                .andExpect(status().isNotFound());

        // rematch: explicit id of a fully attributed conversion is re-evaluated but identical -> no new version
        mockMvc.perform(post(WS + "/conversions/rematch", ws).header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.member()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"all\":true}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(WS + "/conversions/rematch", ws).header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"conversionIds\":[\"" + c1 + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tried").value(1))
                .andExpect(jsonPath("$.matched").value(1))
                .andExpect(jsonPath("$.changed").value(0))
                .andExpect(jsonPath("$.truncated").value(false));
        assertEquals(1, count("SELECT COUNT(*) FROM attribution_records WHERE conversion_id = ?", c1));
        assertEquals(1, count("SELECT attribution_version FROM conversions WHERE id = ?", c1));
        assertEquals(1, audit(ws, "TRACKING_CONVERSIONS_REMATCHED"));

        // add the missing mapping for campaign 777, then all=true rematches C4 -> new attribution version 2
        mapping(fixture.workspace(), fixture.networkAccountId(), CUSTOMER, "777", "555", "777");
        String rematch = mockMvc.perform(post(WS + "/conversions/rematch", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"all\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(1))
                .andExpect(jsonPath("$.matched").value(1))
                .andReturn().getResponse().getContentAsString();
        UUID c4 = UUID.fromString(stringQuery("SELECT id::text FROM conversions WHERE workspace_id = ? AND external_conversion_id = 'C4'", ws));
        assertEquals("MATCHED", stringQuery("SELECT match_status FROM conversions WHERE id = ?", c4));
        assertEquals("CLICK", stringQuery("SELECT attribution_level FROM conversions WHERE id = ?", c4));
        assertEquals(day, jdbcTemplate.queryForObject("SELECT campaign_local_date FROM conversions WHERE id = ?", LocalDate.class, c4));
        assertEquals(2, count("SELECT attribution_version FROM conversions WHERE id = ?", c4));
        assertEquals(2, count("SELECT COUNT(*) FROM attribution_records WHERE conversion_id = ?", c4));
        assertEquals(1, count("SELECT COUNT(*) FROM attribution_records WHERE conversion_id = ? AND is_current AND attribution_version = 2 AND attribution_status = 'ATTRIBUTED'", c4));
        assertEquals(1, count("SELECT COUNT(*) FROM attribution_records WHERE conversion_id = ? AND NOT is_current AND attribution_version = 1 AND attribution_status = 'UNMATCHED'", c4));
        assertEquals(2, audit(ws, "TRACKING_CONVERSIONS_REMATCHED"));
        // idempotent: the same selector re-evaluates the remaining UNMATCHED conversion (C2, malformed subid)
        // but changes nothing (identical resolution -> no new version)
        mockMvc.perform(post(WS + "/conversions/rematch", ws).header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"all\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tried").value(1))
                .andExpect(jsonPath("$.unmatched").value(1))
                .andExpect(jsonPath("$.changed").value(0));
        // explicit id re-evaluated: identical result -> still 2 versions
        mockMvc.perform(post(WS + "/conversions/rematch", ws).header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"conversionIds\":[\"" + c4 + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tried").value(1))
                .andExpect(jsonPath("$.changed").value(0));
        assertEquals(2, count("SELECT COUNT(*) FROM attribution_records WHERE conversion_id = ?", c4));
        // date range selector (received_at UTC days)
        mockMvc.perform(post(WS + "/conversions/rematch", ws).header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"dateFrom\":\"" + day.minusDays(1)
                                + "\",\"dateTo\":\"" + day.plusDays(1) + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(0));
        // validation + cross-ws id + error mapping
        mockMvc.perform(post(WS + "/conversions/rematch", ws).header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner()))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(post(WS + "/conversions/rematch", ws).header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"all\":true,\"conversionIds\":[\"" + c1 + "\"]}"))
                .andExpect(status().isBadRequest());
        int auditsBefore = audit(ws, "TRACKING_CONVERSIONS_REMATCHED");
        mockMvc.perform(post(WS + "/conversions/rematch", ws).header(HttpHeaders.AUTHORIZATION, bearerToken(fixture.owner()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"conversionIds\":[\"" + UUID.randomUUID() + "\"]}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONVERSION_NOT_FOUND"));
        assertEquals(auditsBefore, audit(ws, "TRACKING_CONVERSIONS_REMATCHED"));
        String auditMeta = stringQuery("SELECT metadata::text FROM audit_logs WHERE workspace_id = ? AND action = 'TRACKING_CONVERSIONS_REMATCHED' ORDER BY created_at DESC LIMIT 1", ws);
        assertTrue(auditMeta.contains("tried") && auditMeta.contains("matched") && auditMeta.contains("unmatched")
                && auditMeta.contains("ambiguous") && auditMeta.contains("truncated"));
        assertNotNull(rematch);
    }

    private UserAccount user(String prefix) {
        UserAccount user = new UserAccount(prefix + "-" + UUID.randomUUID() + "@example.test", "Track " + prefix,
                passwordEncoder.encode("Test-Password-123!"));
        user.markEmailVerified();
        return userAccountRepository.saveAndFlush(user);
    }

    private void membership(UserAccount user, Workspace workspace, String roleCode) {
        Role role = roleRepository.findByCode(roleCode).orElseThrow();
        WorkspaceMembership membership = new WorkspaceMembership(workspace, user);
        membership.assignRole(role);
        membershipRepository.saveAndFlush(membership);
    }

    private String bearerToken(UserAccount user) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(JwtTokenConstants.ISSUER).subject(user.getId().toString())
                .issuedAt(now).expiresAt(now.plusSeconds(300)).id(UUID.randomUUID().toString())
                .audience(List.of(JwtTokenConstants.AUDIENCE))
                .claim("token_type", JwtTokenConstants.ACCESS_TOKEN_TYPE)
                .claim("email", user.getEmail()).build();
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).type("JWT").keyId(TEST_JWT_KEY_ID).build();
        return "Bearer " + jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private String stringQuery(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, String.class, args);
    }

    private int audit(UUID workspaceId, String action) {
        return count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = ?", workspaceId, action);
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
                Path directory = Files.createTempDirectory("affiliateos-tracking-api-jwt-");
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
