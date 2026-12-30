package com.affiliateos.backend.tracking.web;

import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.domain.Offer;
import com.affiliateos.backend.affiliate.domain.Program;
import com.affiliateos.backend.affiliate.infrastructure.AffiliateNetworkRepository;
import com.affiliateos.backend.affiliate.infrastructure.NetworkAccountRepository;
import com.affiliateos.backend.affiliate.infrastructure.OfferRepository;
import com.affiliateos.backend.affiliate.infrastructure.ProgramRepository;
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
import com.affiliateos.backend.tracking.application.TrackingHashes;
import com.affiliateos.backend.tracking.domain.NetworkAccountWebhook;
import com.affiliateos.backend.tracking.infrastructure.NetworkAccountWebhookRepository;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP + PostgreSQL coverage of the postback ingress (4.6.2): lifecycle,
 * idempotency, R3-01 subid negative cases, outbox events and ingress semantics.
 * Anonymous route (token in path); HMAC is covered by a separate class.
 */
@SpringBootTest(properties = {"management.health.redis.enabled=false"})
@AutoConfigureMockMvc
@Testcontainers
class PostbackWebhookPostgresIntegrationTests {

    private static final String BASE = "/api/v1/webhooks/affiliate/{networkSlug}/{webhookToken}";
    private static final String SLUG = "bonusarrive";
    private static final String CUSTOMER_A = "1234567890";
    private static final String CUSTOMER_B = "9876543210";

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
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private WorkspaceRepository workspaceRepository;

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

    @Autowired
    private NetworkAccountWebhookRepository webhookRepository;

    private record Ids(UUID campaignId, UUID adGroupId, UUID offerId) {
    }

    private record Fixture(Workspace workspace, String token, Ids campaignA, Ids campaignB) {
    }

    private Fixture setup() {
        Workspace workspace = workspaceRepository.saveAndFlush(
                new Workspace("Postback", "pb-" + UUID.randomUUID()));
        UUID networkId = networkRepository.findByCode("bonusarrive").orElseThrow().getId();
        NetworkAccount networkAccount = networkAccountRepository.saveAndFlush(NetworkAccount.create(
                workspace.getId(), networkId, "Network account " + UUID.randomUUID(),
                "publisher-" + UUID.randomUUID().toString().substring(0, 8), "bonusarrive", "v1", null));
        String token = "tok-" + UUID.randomUUID();
        webhookRepository.saveAndFlush(NetworkAccountWebhook.create(
                workspace.getId(), networkAccount.getId(), TrackingHashes.sha256Hex(token), null, Instant.now()));
        trafficSourceAccountRepository.saveAndFlush(TrafficSourceAccount.create(
                workspace.getId(), "GOOGLE_ADS", CUSTOMER_A, "Main A", "USD", "Asia/Shanghai", null, null));
        trafficSourceAccountRepository.saveAndFlush(TrafficSourceAccount.create(
                workspace.getId(), "GOOGLE_ADS", CUSTOMER_B, "Main B", "USD", "America/New_York", null, null));

        Ids a = mapping(workspace, networkAccount.getId(), CUSTOMER_A, "111", "222", "A");
        mapping(workspace, networkAccount.getId(), CUSTOMER_A, "111", "", "A");
        Ids b = mapping(workspace, networkAccount.getId(), CUSTOMER_B, "111", "222", "B");
        mapping(workspace, networkAccount.getId(), CUSTOMER_B, "111", "", "B");
        mapping(workspace, networkAccount.getId(), CUSTOMER_B, "999", "888", "B");
        mapping(workspace, networkAccount.getId(), CUSTOMER_B, "999", "", "B");
        return new Fixture(workspace, token, a, b);
    }

    private Ids mapping(Workspace workspace, UUID networkAccountId, String customer, String extCampaign,
                        String extAdGroup, String code) {
        Program program = programRepository.saveAndFlush(Program.create(
                workspace.getId(), networkAccountId, null, "Program " + UUID.randomUUID(),
                null, null, null, null, null));
        Offer offer = offerRepository.saveAndFlush(Offer.create(
                workspace.getId(), program.getId(), null, "Offer " + code, null,
                "https://brand.example/landing", "https://www.bonusarrive.com/link?ad=1&c=2&url=",
                null, List.of("US"), null, "USD", null, null, null));
        UUID trafficSourceId = trafficSourceRepository.findByCode("GOOGLE_ADS").orElseThrow().getId();
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        Campaign campaign = campaignRepository.saveAndFlush(Campaign.create(
                workspace.getId(), trafficSourceId, offer.getId(), "Campaign " + code + " " + suffix,
                "c-" + suffix, null, "US", null, null, null, TargetType.NONE, null, null, null, null, null, null));
        AdGroup group = adGroupRepository.saveAndFlush(
                AdGroup.create(workspace.getId(), campaign.getId(), "Main"));
        mappingRepository.saveAndFlush(CampaignAdMapping.create(
                workspace.getId(), "GOOGLE_ADS", customer, extCampaign, extAdGroup, "",
                campaign.getId(), extAdGroup.isEmpty() ? null : group.getId(), null, offer.getId(), "US"));
        return new Ids(campaign.getId(), extAdGroup.isEmpty() ? null : group.getId(), offer.getId());
    }

    private ResultActions postJson(String token, String json) throws Exception {
        return mockMvc.perform(post(BASE, SLUG, token)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static String postback(String orderId, String status, String subid, String sub2id, String extra) {
        StringBuilder json = new StringBuilder("{");
        json.append("\"order_id\":\"").append(orderId).append("\",");
        json.append("\"status\":\"").append(status).append("\",");
        if (subid != null) {
            json.append("\"subid\":\"").append(subid).append("\",");
        }
        if (sub2id != null) {
            json.append("\"sub2id\":\"").append(sub2id).append("\",");
        }
        json.append("\"amount\":\"120.00\",\"currency\":\"USD\",\"commission\":\"9.60\",");
        json.append("\"commission_currency\":\"USD\",\"conversion_time\":\"2026-12-29T17:00:00Z\"");
        if (extra != null) {
            json.append(",").append(extra);
        }
        return json.append("}").toString();
    }

    @Test
    void shouldIngestPostbackLifecycleWithAttributionOutboxAndIdempotency() throws Exception {
        Fixture fixture = setup();
        UUID ws = fixture.workspace().getId();
        String created = postback("B123", "pending", "111_" + CUSTOMER_A, "222_Cj0_x", null);

        postJson(fixture.token(), created)
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("ACCEPTED"));

        UUID conversionId = UUID.fromString(jdbcTemplate.queryForObject(
                "SELECT id::text FROM conversions WHERE workspace_id = ? AND external_conversion_id = 'B123'",
                String.class, ws));
        assertEquals("PENDING", stringQuery("SELECT status FROM conversions WHERE id = ?", conversionId));
        assertEquals("MATCHED", stringQuery("SELECT match_status FROM conversions WHERE id = ?", conversionId));
        assertEquals("CLICK", stringQuery("SELECT attribution_level FROM conversions WHERE id = ?", conversionId));
        assertEquals(CUSTOMER_A, stringQuery("SELECT external_account_id FROM conversions WHERE id = ?", conversionId));
        assertEquals("111", stringQuery("SELECT external_campaign_id FROM conversions WHERE id = ?", conversionId));
        assertEquals("222", stringQuery("SELECT external_adgroup_id FROM conversions WHERE id = ?", conversionId));
        assertEquals("Cj0_x", stringQuery("SELECT external_click_id FROM conversions WHERE id = ?", conversionId));
        assertEquals("Cj0_x", stringQuery("SELECT gclid FROM conversions WHERE id = ?", conversionId));
        assertEquals("111", stringQuery("SELECT google_ads_campaign_id FROM conversions WHERE id = ?", conversionId));
        assertEquals(fixture.campaignA().campaignId().toString(),
                stringQuery("SELECT campaign_id::text FROM conversions WHERE id = ?", conversionId));
        assertEquals(fixture.campaignA().adGroupId().toString(),
                stringQuery("SELECT adgroup_id::text FROM conversions WHERE id = ?", conversionId));
        assertEquals(fixture.campaignA().offerId().toString(),
                stringQuery("SELECT offer_id::text FROM conversions WHERE id = ?", conversionId));
        // 2026-12-29T17:00:00Z is 2026-12-30 01:00 in Asia/Shanghai
        assertEquals(LocalDate.of(2026, 12, 30), jdbcTemplate.queryForObject(
                "SELECT campaign_local_date FROM conversions WHERE id = ?", LocalDate.class, conversionId));
        assertEquals(1, count("SELECT attribution_version FROM conversions WHERE id = ?", conversionId));
        assertEquals(new BigDecimal("120.000000"),
                jdbcTemplate.queryForObject("SELECT amount FROM conversions WHERE id = ?", BigDecimal.class, conversionId));
        assertEquals(1, count("SELECT COUNT(*) FROM attribution_records WHERE workspace_id = ?", ws));
        assertEquals("ATTRIBUTED", stringQuery("SELECT attribution_status FROM attribution_records WHERE workspace_id = ?", ws));
        assertEquals("R3-01-v1", stringQuery("SELECT rule_version FROM attribution_records WHERE workspace_id = ?", ws));
        assertEquals("v1", stringQuery("SELECT attribution_model_version FROM attribution_records WHERE workspace_id = ?", ws));
        assertEquals("platform", stringQuery("SELECT attribution_window FROM attribution_records WHERE workspace_id = ?", ws));
        assertEquals("PLATFORM_LAST_CLICK_SUBID",
                stringQuery("SELECT attribution_method FROM attribution_records WHERE workspace_id = ?", ws));
        assertEquals("Cj0_x", stringQuery("SELECT external_click_id FROM attribution_records WHERE workspace_id = ?", ws));
        assertTrue(jdbcTemplate.queryForObject(
                "SELECT is_current FROM attribution_records WHERE workspace_id = ?", Boolean.class, ws));
        assertEquals(1, count("SELECT COUNT(*) FROM conversion_status_history WHERE conversion_id = ?", conversionId));
        assertNull(jdbcTemplate.queryForObject(
                "SELECT from_status FROM conversion_status_history WHERE conversion_id = ?", String.class, conversionId));
        assertEquals("PROCESSED", stringQuery("SELECT processing_status FROM webhook_events WHERE workspace_id = ?", ws));
        assertEquals("OK", stringQuery("SELECT auth_result FROM webhook_events WHERE workspace_id = ?", ws));
        assertEquals("B123", stringQuery("SELECT raw_payload->>'order_id' FROM webhook_events WHERE workspace_id = ?", ws));
        assertEquals(1, count("SELECT COUNT(*) FROM outbox_events WHERE workspace_id = ? AND event_type = 'tracking.conversion.created'", ws));
        assertEquals("2026-12-30", stringQuery(
                "SELECT payload->>'campaignLocalDate' FROM outbox_events WHERE workspace_id = ? AND event_type = 'tracking.conversion.created'", ws));
        assertEquals("1", stringQuery(
                "SELECT payload->>'attributionVersion' FROM outbox_events WHERE workspace_id = ? AND event_type = 'tracking.conversion.created'", ws));
        assertEquals("PENDING", stringQuery(
                "SELECT payload->>'status' FROM outbox_events WHERE workspace_id = ? AND event_type = 'tracking.conversion.created'", ws));
        assertEquals("Cj0_x", stringQuery(
                "SELECT payload->>'externalClickId' FROM outbox_events WHERE workspace_id = ? AND event_type = 'tracking.conversion.created'", ws));
        assertEquals("BONUSARRIVE", stringQuery(
                "SELECT payload->>'networkCode' FROM outbox_events WHERE workspace_id = ? AND event_type = 'tracking.conversion.created'", ws));
        assertEquals(0, count("SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ?", ws));

        // identical replay: event-level duplicate, no side effects
        postJson(fixture.token(), created)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DUPLICATE"));
        assertEquals(1, count("SELECT COUNT(*) FROM webhook_events WHERE workspace_id = ?", ws));
        assertEquals(1, count("SELECT COUNT(*) FROM outbox_events WHERE workspace_id = ?", ws));
        assertEquals(1, count("SELECT COUNT(*) FROM conversion_status_history WHERE conversion_id = ?", conversionId));

        // status approved: new event, history, status_changed outbox
        postJson(fixture.token(), postback("B123", "approved", "111_" + CUSTOMER_A, "222_Cj0_x", null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
        assertEquals("APPROVED", stringQuery("SELECT status FROM conversions WHERE id = ?", conversionId));
        assertEquals(2, count("SELECT COUNT(*) FROM conversion_status_history WHERE conversion_id = ?", conversionId));
        assertEquals(1, count("SELECT COUNT(*) FROM outbox_events WHERE workspace_id = ? AND event_type = 'tracking.conversion.status_changed'", ws));
        assertEquals("PENDING", stringQuery(
                "SELECT payload->>'previousStatus' FROM outbox_events WHERE workspace_id = ? AND event_type = 'tracking.conversion.status_changed'", ws));
        assertEquals("APPROVED", stringQuery(
                "SELECT payload->>'status' FROM outbox_events WHERE workspace_id = ? AND event_type = 'tracking.conversion.status_changed'", ws));
        assertEquals("2026-12-30", stringQuery(
                "SELECT payload->>'campaignLocalDate' FROM outbox_events WHERE workspace_id = ? AND event_type = 'tracking.conversion.status_changed'", ws));
        assertEquals(1, count("SELECT COUNT(*) FROM attribution_records WHERE workspace_id = ?", ws));

        // same status again with a different body: conversion-level duplicate event row, no history/outbox
        postJson(fixture.token(), postback("B123", "approved", "111_" + CUSTOMER_A, "222_Cj0_x", "\"source\":\"email\""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DUPLICATE"));
        assertEquals(3, count("SELECT COUNT(*) FROM webhook_events WHERE workspace_id = ?", ws));
        assertEquals(1, count("SELECT COUNT(*) FROM webhook_events WHERE workspace_id = ? AND processing_status = 'DUPLICATE'", ws));
        assertEquals(2, count("SELECT COUNT(*) FROM conversion_status_history WHERE conversion_id = ?", conversionId));
        assertEquals(2, count("SELECT COUNT(*) FROM outbox_events WHERE workspace_id = ?", ws));

        // illegal transition APPROVED -> REJECTED: state unchanged, event IGNORED, quality flag
        postJson(fixture.token(), postback("B123", "rejected", "111_" + CUSTOMER_A, "222_Cj0_x", null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IGNORED"));
        assertEquals("APPROVED", stringQuery("SELECT status FROM conversions WHERE id = ?", conversionId));
        assertEquals(2, count("SELECT COUNT(*) FROM conversion_status_history WHERE conversion_id = ?", conversionId));
        assertEquals(2, count("SELECT COUNT(*) FROM outbox_events WHERE workspace_id = ?", ws));
        assertEquals(1, count("SELECT COUNT(*) FROM data_quality_events WHERE workspace_id = ? AND code = 'INVALID_STATUS_TRANSITION'", ws));

        // APPROVED -> REVERSED is allowed (terminal)
        postJson(fixture.token(), postback("B123", "reversed", "111_" + CUSTOMER_A, "222_Cj0_x", null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
        assertEquals("REVERSED", stringQuery("SELECT status FROM conversions WHERE id = ?", conversionId));
        assertEquals(3, count("SELECT COUNT(*) FROM conversion_status_history WHERE conversion_id = ?", conversionId));
        assertEquals(3, count("SELECT COUNT(*) FROM outbox_events WHERE workspace_id = ?", ws));

        // terminal REVERSED -> APPROVED is illegal; nothing changes. Use a fresh body (extra
        // param) so this is a new event rather than the earlier approved replay (which is DUPLICATE).
        postJson(fixture.token(), postback("B123", "approved", "111_" + CUSTOMER_A, "222_Cj0_x", "\"gateway\":\"retry\""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IGNORED"));
        assertEquals("REVERSED", stringQuery("SELECT status FROM conversions WHERE id = ?", conversionId));
        assertEquals(3, count("SELECT COUNT(*) FROM conversion_status_history WHERE conversion_id = ?", conversionId));
        assertEquals(3, count("SELECT COUNT(*) FROM outbox_events WHERE workspace_id = ?", ws));
    }

    @Test
    void shouldHandleSubidAndSub2idNegativeCasesPerR301() throws Exception {
        Fixture fixture = setup();
        UUID ws = fixture.workspace().getId();

        // 1. malformed / old-format subid -> UNMATCHED + PARAM_FORMAT_INVALID (no implicit single-account guess)
        String[] badSubids = {null, "111", "111_", "_" + CUSTOMER_A, "111_123_456", "111_abc", "111_123"};
        int index = 0;
        for (String subid : badSubids) {
            String orderId = "M" + (index++);
            postJson(fixture.token(), postback(orderId, "pending", subid, "222_Cj0_x", null))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("UNMATCHED"));
            UUID conversionId = UUID.fromString(jdbcTemplate.queryForObject(
                    "SELECT id::text FROM conversions WHERE workspace_id = ? AND external_conversion_id = ?",
                    String.class, ws, orderId));
            assertEquals("UNMATCHED", stringQuery("SELECT match_status FROM conversions WHERE id = ?", conversionId));
            assertEquals("NONE", stringQuery("SELECT attribution_level FROM conversions WHERE id = ?", conversionId));
            assertNull(jdbcTemplate.queryForObject(
                    "SELECT campaign_local_date FROM conversions WHERE id = ?", LocalDate.class, conversionId));
            assertNull(jdbcTemplate.queryForObject(
                    "SELECT campaign_id FROM conversions WHERE id = ?", String.class, conversionId));
            assertEquals(1, count("SELECT COUNT(*) FROM attribution_records WHERE conversion_id = ? AND attribution_status = 'UNMATCHED'", conversionId));
            assertTrue(count("SELECT COUNT(*) FROM data_quality_events WHERE workspace_id = ? AND code = 'PARAM_FORMAT_INVALID' AND entity_id = ?", ws, conversionId) >= 1);
        }

        // 2. unknown customer -> UNMATCHED + CUSTOMER_UNKNOWN, no fallback to A/B
        postJson(fixture.token(), postback("U1", "pending", "111_5555555555", "222_Cj0_x", null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNMATCHED"));
        assertEquals("UNMATCHED", stringQuery(
                "SELECT match_status FROM conversions WHERE workspace_id = ? AND external_conversion_id = 'U1'", ws));
        assertTrue(count("SELECT COUNT(*) FROM data_quality_events WHERE workspace_id = ? AND code = 'CUSTOMER_UNKNOWN'", ws) >= 1);

        // 3. customer A exists but has no campaign 999 while customer B has 999 -> UNMATCHED + CUSTOMER_NOT_MAPPED
        postJson(fixture.token(), postback("C1", "pending", "999_" + CUSTOMER_A, "888_Cj0_x", null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNMATCHED"));
        assertEquals("UNMATCHED", stringQuery(
                "SELECT match_status FROM conversions WHERE workspace_id = ? AND external_conversion_id = 'C1'", ws));
        assertTrue(count("SELECT COUNT(*) FROM data_quality_events WHERE workspace_id = ? AND code = 'CUSTOMER_NOT_MAPPED'", ws) >= 1);

        // 4. dual accounts with the same campaign id: each resolves to its own mapping, no ambiguity
        postJson(fixture.token(), postback("D1", "pending", "111_" + CUSTOMER_A, "222_Cj0_x", null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
        postJson(fixture.token(), postback("D2", "pending", "111_" + CUSTOMER_B, "222_Cj0_x", null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
        assertEquals(fixture.campaignA().campaignId().toString(), stringQuery(
                "SELECT campaign_id::text FROM conversions WHERE workspace_id = ? AND external_conversion_id = 'D1'", ws));
        assertEquals(fixture.campaignB().campaignId().toString(), stringQuery(
                "SELECT campaign_id::text FROM conversions WHERE workspace_id = ? AND external_conversion_id = 'D2'", ws));
        assertEquals(0, count("SELECT COUNT(*) FROM conversions WHERE workspace_id = ? AND match_status = 'AMBIGUOUS'", ws));
        assertEquals(0, count("SELECT COUNT(*) FROM data_quality_events WHERE workspace_id = ? AND code = 'ATTRIBUTION_AMBIGUOUS'", ws));

        // 5. gclid with underscores keeps the full gclid after the first underscore
        postJson(fixture.token(), postback("G1", "pending", "111_" + CUSTOMER_A, "222_Cj0_x_y", null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
        assertEquals("Cj0_x_y", stringQuery(
                "SELECT external_click_id FROM conversions WHERE workspace_id = ? AND external_conversion_id = 'G1'", ws));

        // 6. missing sub2id -> CAMPAIGN / PARTIAL, still attributed, campaign_local_date set
        postJson(fixture.token(), postback("N1", "pending", "111_" + CUSTOMER_A, null, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
        assertEquals("CAMPAIGN", stringQuery(
                "SELECT attribution_level FROM conversions WHERE workspace_id = ? AND external_conversion_id = 'N1'", ws));
        assertEquals("MATCHED", stringQuery(
                "SELECT match_status FROM conversions WHERE workspace_id = ? AND external_conversion_id = 'N1'", ws));
        assertEquals("PARTIAL", stringQuery(
                "SELECT attribution_status FROM attribution_records WHERE conversion_id = (SELECT id FROM conversions WHERE workspace_id = ? AND external_conversion_id = 'N1')", ws));
        assertEquals(LocalDate.of(2026, 12, 30), jdbcTemplate.queryForObject(
                "SELECT campaign_local_date FROM conversions WHERE workspace_id = ? AND external_conversion_id = 'N1'",
                LocalDate.class, ws));
        assertTrue(count("SELECT COUNT(*) FROM data_quality_events WHERE workspace_id = ? AND code = 'GCLID_MISSING'", ws) >= 1);

        // 7. malformed adgroupid in sub2id -> campaign-level degradation with PARAM_FORMAT_INVALID + GCLID_MISSING
        postJson(fixture.token(), postback("N2", "pending", "111_" + CUSTOMER_A, "abc_Cj0", null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
        assertEquals("CAMPAIGN", stringQuery(
                "SELECT attribution_level FROM conversions WHERE workspace_id = ? AND external_conversion_id = 'N2'", ws));

        // 8. invalid gclid characters -> ADGROUP (attributed) with null click id and GCLID_MISSING
        postJson(fixture.token(), postback("N3", "pending", "111_" + CUSTOMER_A, "222_Cj0 KCQ!", null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
        assertEquals("ADGROUP", stringQuery(
                "SELECT attribution_level FROM conversions WHERE workspace_id = ? AND external_conversion_id = 'N3'", ws));
        assertNull(jdbcTemplate.queryForObject(
                "SELECT external_click_id FROM conversions WHERE workspace_id = ? AND external_conversion_id = 'N3'", String.class, ws));

        // 9. valid customer but no mapping anywhere -> UNMATCHED + MAPPING_MISSING
        postJson(fixture.token(), postback("N4", "pending", "777_" + CUSTOMER_A, "222_Cj0_x", null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNMATCHED"));
        assertEquals("UNMATCHED", stringQuery(
                "SELECT match_status FROM conversions WHERE workspace_id = ? AND external_conversion_id = 'N4'", ws));
        assertTrue(count("SELECT COUNT(*) FROM data_quality_events WHERE workspace_id = ? AND code = 'MAPPING_MISSING'", ws) >= 1);
    }

    @Test
    void shouldEnforceTokenSlugBodyAndFormatSemantics() throws Exception {
        Fixture fixture = setup();
        UUID ws = fixture.workspace().getId();

        // bad token -> generic 401, nothing stored
        postJson("wrong-token", postback("T1", "pending", "111_" + CUSTOMER_A, "222_Cj0_x", null))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        assertEquals(0, count("SELECT COUNT(*) FROM webhook_events WHERE workspace_id = ?", ws));

        // network slug must match the token account's network
        postJson(fixture.token(), postback("T1", "pending", "111_" + CUSTOMER_A, "222_Cj0_x", null))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/webhooks/affiliate/impact/{webhookToken}", fixture.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(postback("T2", "pending", "111_" + CUSTOMER_A, "222_Cj0_x", null)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        // revoked token -> 401
        NetworkAccount otherAccount = networkAccountRepository.saveAndFlush(NetworkAccount.create(
                ws, networkRepository.findByCode("bonusarrive").orElseThrow().getId(),
                "Revoked token account", "publisher-" + UUID.randomUUID().toString().substring(0, 8),
                "bonusarrive", "v1", null));
        String revokedToken = "revoked-" + UUID.randomUUID();
        NetworkAccountWebhook revoked = NetworkAccountWebhook.create(ws, otherAccount.getId(),
                TrackingHashes.sha256Hex(revokedToken), null, Instant.now());
        revoked.revoke(Instant.now());
        webhookRepository.saveAndFlush(revoked);
        postJson(revokedToken, postback("T3", "pending", "111_" + CUSTOMER_A, "222_Cj0_x", null))
                .andExpect(status().isUnauthorized());

        // malformed JSON / missing required fields / bad numbers -> 400
        mockMvc.perform(post(BASE, SLUG, fixture.token()).contentType(MediaType.APPLICATION_JSON).content("{bad"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        postJson(fixture.token(), "{\"status\":\"pending\",\"subid\":\"111_" + CUSTOMER_A + "\"}")
                .andExpect(status().isBadRequest());
        postJson(fixture.token(), "{\"order_id\":\"X1\",\"subid\":\"111_" + CUSTOMER_A + "\"}")
                .andExpect(status().isBadRequest());
        postJson(fixture.token(), "{\"order_id\":\"X2\",\"status\":\"pending\",\"amount\":\"-5\",\"currency\":\"USD\"}")
                .andExpect(status().isBadRequest());
        postJson(fixture.token(), "{\"order_id\":\"X3\",\"status\":\"pending\",\"amount\":\"5.00\"}")
                .andExpect(status().isBadRequest());
        postJson(fixture.token(), "{\"order_id\":\"X4\",\"status\":\"pending\",\"conversion_time\":\"not-a-date\"}")
                .andExpect(status().isBadRequest());

        // unknown conversion status -> 200 IGNORED + quality event, no conversion
        postJson(fixture.token(), postback("X5", "weird", "111_" + CUSTOMER_A, "222_Cj0_x", null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IGNORED"));
        assertEquals(0, count("SELECT COUNT(*) FROM conversions WHERE workspace_id = ? AND external_conversion_id = 'X5'", ws));
        assertTrue(count("SELECT COUNT(*) FROM data_quality_events WHERE workspace_id = ? AND code = 'UNKNOWN_CONVERSION_STATUS'", ws) >= 1);

        // oversized body -> 413
        String big = "{\"order_id\":\"BIG\",\"status\":\"pending\",\"pad\":\"" + "a".repeat(33_000) + "\"}";
        assertTrue(big.getBytes().length > 32_768);
        postJson(fixture.token(), big)
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.code").value("PAYLOAD_TOO_LARGE"));

        // GET query postback
        mockMvc.perform(get(BASE, SLUG, fixture.token())
                        .param("order_id", "GQ1")
                        .param("status", "pending")
                        .param("subid", "111_" + CUSTOMER_A)
                        .param("sub2id", "222_Cj0_x"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
        assertEquals("CLICK", stringQuery(
                "SELECT attribution_level FROM conversions WHERE workspace_id = ? AND external_conversion_id = 'GQ1'", ws));
        mockMvc.perform(get(BASE, SLUG, fixture.token()))
                .andExpect(status().isBadRequest());

        // form-urlencoded POST
        mockMvc.perform(post(BASE, SLUG, fixture.token())
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .content("order_id=FR1&status=approved&subid=111_" + CUSTOMER_A + "&sub2id=222_Cj0_x"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
        assertEquals("APPROVED", stringQuery(
                "SELECT status FROM conversions WHERE workspace_id = ? AND external_conversion_id = 'FR1'", ws));
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private String stringQuery(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, String.class, args);
    }
}
