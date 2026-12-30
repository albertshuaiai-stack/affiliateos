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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP + PostgreSQL coverage of the Google Ads metrics push (4.6.3): batch
 * idempotency, upsert/corrections, partial row rejection, freshness /
 * completeness state transitions, quality events, token/auth and isolation.
 */
@SpringBootTest(properties = {"management.health.redis.enabled=false"})
@AutoConfigureMockMvc
@Testcontainers
class GoogleAdsMetricsPushPostgresIntegrationTests {

    private static final String PATH = "/api/v1/integrations/google-ads/metrics";
    private static final String TOKEN_HEADER = "X-AO-Integration-Token";
    private static final String CUSTOMER_A = "1234567890";
    private static final String CUSTOMER_B = "9876543210";
    private static final String CURRENCY = "CNY";
    private static final String TIMEZONE = "Asia/Shanghai";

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

    private record Fixture(Workspace workspace, UUID accountA, String tokenA) {
    }

    private Fixture setup() {
        Workspace workspace = workspaceRepository.saveAndFlush(
                new Workspace("Metrics", "mx-" + UUID.randomUUID()));
        UUID networkId = networkRepository.findByCode("bonusarrive").orElseThrow().getId();
        NetworkAccount networkAccount = networkAccountRepository.saveAndFlush(NetworkAccount.create(
                workspace.getId(), networkId, "Network account " + UUID.randomUUID(),
                "publisher-" + UUID.randomUUID().toString().substring(0, 8), "bonusarrive", "v1", null));
        String token = "mx-" + UUID.randomUUID();
        TrafficSourceAccount account = trafficSourceAccountRepository.saveAndFlush(TrafficSourceAccount.create(
                workspace.getId(), "GOOGLE_ADS", CUSTOMER_A, "Main A", CURRENCY, TIMEZONE,
                TrackingHashes.sha256Hex(token), null));
        mapping(workspace, networkAccount.getId(), CUSTOMER_A, "111", "222", "A");
        mapping(workspace, networkAccount.getId(), CUSTOMER_A, "111", "", "A");
        return new Fixture(workspace, account.getId(), token);
    }

    private String newTokenFor(Workspace workspace, String customer) {
        String token = "mx-" + UUID.randomUUID();
        trafficSourceAccountRepository.saveAndFlush(TrafficSourceAccount.create(
                workspace.getId(), "GOOGLE_ADS", customer, "Account " + customer, CURRENCY, TIMEZONE,
                TrackingHashes.sha256Hex(token), null));
        return token;
    }

    private void mapping(Workspace workspace, UUID networkAccountId, String customer, String extCampaign,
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
                "mc-" + suffix, null, "US", null, null, null, TargetType.NONE, null, null, null, null, null, null));
        AdGroup group = adGroupRepository.saveAndFlush(
                AdGroup.create(workspace.getId(), campaign.getId(), "Main"));
        mappingRepository.saveAndFlush(CampaignAdMapping.create(
                workspace.getId(), "GOOGLE_ADS", customer, extCampaign, extAdGroup, "",
                campaign.getId(), extAdGroup.isEmpty() ? null : group.getId(), null, offer.getId(), "US"));
    }

    private ResultActions postBatch(String token, String customer, String batchId, String currency, String timezone,
                                    String rowsJson) throws Exception {
        String body = "{\"customerId\":\"" + customer + "\",\"batchId\":\"" + batchId + "\",\"currency\":\""
                + currency + "\",\"timezone\":\"" + timezone + "\",\"rows\":[" + rowsJson + "]}";
        MockHttpServletRequestBuilder request = post(PATH).contentType(MediaType.APPLICATION_JSON).content(body);
        if (token != null) {
            request.header(TOKEN_HEADER, token);
        }
        return mockMvc.perform(request);
    }

    private String rows(String... entries) {
        return String.join(",", entries);
    }

    private String row(String campaign, String adGroup, LocalDate date, long impressions, long clicks, String cost) {
        String adGroupPart = adGroup == null ? "" : "\"adgroupId\":\"" + adGroup + "\",";
        return "{\"campaignId\":\"" + campaign + "\"," + adGroupPart + "\"date\":\"" + date
                + "\",\"impressions\":" + impressions + ",\"clicks\":" + clicks + ",\"cost\":\"" + cost + "\"}";
    }

    @Test
    void shouldPushBatchUpsertCorrectionsAndComputeFreshnessAndCompleteness() throws Exception {
        Fixture fixture = setup();
        UUID ws = fixture.workspace().getId();
        ZoneId zone = ZoneId.of(TIMEZONE);
        LocalDate today = LocalDate.now(zone);
        LocalDate dayBefore = today.minusDays(2);
        LocalDate dayAfter = today.plusDays(1);
        String token = fixture.tokenA();

        // Batch 1: full coverage for a date whose cutoff has passed -> COMPLETE
        UUID batch1 = UUID.randomUUID();
        postBatch(token, CUSTOMER_A, batch1.toString(), CURRENCY, TIMEZONE, rows(
                row("111", "222", dayBefore, 5000, 230, "160.00"),
                row("111", null, dayBefore, 5000, 230, "160.00")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.batchId").value(batch1.toString()))
                .andExpect(jsonPath("$.accepted").value(2))
                .andExpect(jsonPath("$.rejected").value(0))
                .andExpect(jsonPath("$.upserted").value(2))
                .andExpect(jsonPath("$.replayed").value(false));
        assertEquals("PROCESSED", stringQuery(
                "SELECT status FROM google_ads_metric_batches WHERE workspace_id = ? AND batch_id = ?", ws, batch1));
        UUID batchRow1 = UUID.fromString(stringQuery(
                "SELECT id::text FROM google_ads_metric_batches WHERE workspace_id = ? AND batch_id = ?", ws, batch1));
        assertEquals(2, count("SELECT COUNT(*) FROM google_ads_daily_metrics WHERE workspace_id = ?", ws));
        assertEquals("FRESH", stringQuery("SELECT status FROM data_sync_state WHERE workspace_id = ?", ws));
        assertEquals(batchRow1.toString(), stringQuery(
                "SELECT last_push_batch_id::text FROM data_sync_state WHERE workspace_id = ?", ws));
        assertEquals(dayBefore, jdbcTemplate.queryForObject(
                "SELECT last_report_date FROM data_sync_state WHERE workspace_id = ?", LocalDate.class, ws));
        assertEquals("COMPLETE", stringQuery(
                "SELECT state FROM metric_day_state WHERE workspace_id = ? AND report_date = ?", ws, dayBefore));
        assertEquals(new BigDecimal("1.000000"), jdbcTemplate.queryForObject(
                "SELECT coverage_ratio FROM metric_day_state WHERE workspace_id = ? AND report_date = ?",
                BigDecimal.class, ws, dayBefore));
        assertEquals(2, count("SELECT expected_rows FROM metric_day_state WHERE workspace_id = ? AND report_date = ?", ws, dayBefore));
        assertEquals(0, count("SELECT missing_rows FROM metric_day_state WHERE workspace_id = ? AND report_date = ?", ws, dayBefore));

        // Replay of the same batch: idempotent 200 with previous result, no duplicate batch row, no side effects
        Instant firstReceived = jdbcTemplate.queryForObject(
                "SELECT max(received_at) FROM google_ads_daily_metrics WHERE workspace_id = ?", Instant.class, ws);
        Thread.sleep(20);
        postBatch(token, CUSTOMER_A, batch1.toString(), CURRENCY, TIMEZONE, rows(
                row("111", "222", dayBefore, 9999, 999, "1.00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(true))
                .andExpect(jsonPath("$.accepted").value(2))
                .andExpect(jsonPath("$.rejected").value(0));
        assertEquals(1, count("SELECT COUNT(*) FROM google_ads_metric_batches WHERE workspace_id = ? AND batch_id = ?", ws, batch1));
        assertEquals(2, count("SELECT COUNT(*) FROM google_ads_daily_metrics WHERE workspace_id = ?", ws));
        assertEquals(firstReceived, jdbcTemplate.queryForObject(
                "SELECT max(received_at) FROM google_ads_daily_metrics WHERE workspace_id = ?", Instant.class, ws));
        assertEquals(5000L, jdbcTemplate.queryForObject(
                "SELECT impressions FROM google_ads_daily_metrics WHERE workspace_id = ? AND google_ads_adgroup_id = '222'",
                Long.class, ws));
        assertEquals(1, count("SELECT COUNT(*) FROM data_quality_events WHERE workspace_id = ? AND code = 'DUPLICATE_BATCH'", ws));

        // Correction batch: same cell, changed cost -> CORRECTION_RECEIVED, last-write-wins
        UUID batch2 = UUID.randomUUID();
        postBatch(token, CUSTOMER_A, batch2.toString(), CURRENCY, TIMEZONE, rows(
                row("111", "222", dayBefore, 5000, 230, "170.00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(1))
                .andExpect(jsonPath("$.rejected").value(0));
        assertEquals(new BigDecimal("170.000000"), jdbcTemplate.queryForObject(
                "SELECT cost FROM google_ads_daily_metrics WHERE workspace_id = ? AND google_ads_adgroup_id = '222'",
                BigDecimal.class, ws));
        assertEquals(1, count("SELECT COUNT(*) FROM data_quality_events WHERE workspace_id = ? AND code = 'CORRECTION_RECEIVED'", ws));
        assertTrue(count("SELECT COUNT(*) FROM data_quality_events WHERE workspace_id = ? AND code = 'LATE_PUSH'", ws) >= 1);
        assertEquals("COMPLETE", stringQuery(
                "SELECT state FROM metric_day_state WHERE workspace_id = ? AND report_date = ?", ws, dayBefore));
        assertEquals(2, count("SELECT COUNT(*) FROM google_ads_metric_batches WHERE workspace_id = ?", ws));

        // PROVISIONAL: full coverage for a date before its cutoff (today+1) never becomes COMPLETE
        UUID batch3 = UUID.randomUUID();
        postBatch(token, CUSTOMER_A, batch3.toString(), CURRENCY, TIMEZONE, rows(
                row("111", "222", dayAfter, 10, 1, "1.00"),
                row("111", null, dayAfter, 10, 1, "1.00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(2));
        assertEquals("PROVISIONAL", stringQuery(
                "SELECT state FROM metric_day_state WHERE workspace_id = ? AND report_date = ?", ws, dayAfter));
        assertEquals(new BigDecimal("1.000000"), jdbcTemplate.queryForObject(
                "SELECT coverage_ratio FROM metric_day_state WHERE workspace_id = ? AND report_date = ?",
                BigDecimal.class, ws, dayAfter));

        // PARTIAL: only one of the two expected cells for an earlier date (cutoff passed)
        LocalDate partialDay = today.minusDays(3);
        UUID batch4 = UUID.randomUUID();
        postBatch(token, CUSTOMER_A, batch4.toString(), CURRENCY, TIMEZONE, rows(
                row("111", "222", partialDay, 100, 5, "2.50")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(1));
        assertEquals("PARTIAL", stringQuery(
                "SELECT state FROM metric_day_state WHERE workspace_id = ? AND report_date = ?", ws, partialDay));
        assertEquals(2, count("SELECT expected_rows FROM metric_day_state WHERE workspace_id = ? AND report_date = ?", ws, partialDay));
        assertEquals(1, count("SELECT received_rows FROM metric_day_state WHERE workspace_id = ? AND report_date = ?", ws, partialDay));
        assertEquals(1, count("SELECT missing_rows FROM metric_day_state WHERE workspace_id = ? AND report_date = ?", ws, partialDay));
        assertEquals("WARN", stringQuery(
                "SELECT quality_flag FROM metric_day_state WHERE workspace_id = ? AND report_date = ?", ws, partialDay));
        String missingKeysText = stringQuery(
                "SELECT missing_keys::text FROM metric_day_state WHERE workspace_id = ? AND report_date = ?", ws, partialDay);
        assertTrue(missingKeysText.contains("campaignId") && missingKeysText.contains("adGroupId")
                && missingKeysText.contains("111"));
        assertEquals(1, count("SELECT COUNT(*) FROM data_quality_events WHERE workspace_id = ? AND code = 'MISSING_METRICS_ROWS'", ws));
        assertEquals(1, count("SELECT COUNT(*) FROM data_quality_events WHERE workspace_id = ? AND code = 'PARTIAL_DAY'", ws));
    }

    @Test
    void shouldValidateRowsEnvelopeTokenAndAccountIsolation() throws Exception {
        Fixture fixture = setup();
        UUID ws = fixture.workspace().getId();
        LocalDate today = LocalDate.now(ZoneId.of(TIMEZONE));
        LocalDate validDay = today.minusDays(2);
        LocalDate futureDay = today.plusDays(2);
        String token = fixture.tokenA();

        // bad / missing token
        postBatch("wrong-token", CUSTOMER_A, UUID.randomUUID().toString(), CURRENCY, TIMEZONE,
                row("111", "222", validDay, 1, 1, "1.00"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        postBatch(null, CUSTOMER_A, UUID.randomUUID().toString(), CURRENCY, TIMEZONE,
                row("111", "222", validDay, 1, 1, "1.00"))
                .andExpect(status().isUnauthorized());
        assertEquals(0, count("SELECT COUNT(*) FROM google_ads_metric_batches WHERE workspace_id = ?", ws));

        // all rows rejected -> 400 with row errors, REJECTED batch row, sync failure recorded
        UUID allBad = UUID.randomUUID();
        postBatch(token, CUSTOMER_A, allBad.toString(), CURRENCY, TIMEZONE, row("111", "222", validDay, -5, 1, "1.00"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].code").value("NEGATIVE_VALUE"));
        assertEquals("REJECTED", stringQuery(
                "SELECT status FROM google_ads_metric_batches WHERE workspace_id = ? AND batch_id = ?", ws, allBad));
        assertEquals(1, count("SELECT consecutive_failures FROM data_sync_state WHERE workspace_id = ?", ws));
        assertEquals("VALIDATION_FAILED", stringQuery(
                "SELECT last_error_category FROM data_sync_state WHERE workspace_id = ?", ws));
        assertEquals(0, count("SELECT COUNT(*) FROM google_ads_daily_metrics WHERE workspace_id = ?", ws));
        assertTrue(count("SELECT COUNT(*) FROM data_quality_events WHERE workspace_id = ? AND code = 'NEGATIVE_VALUE'", ws) >= 1);

        // partial acceptance: valid row accepted, invalid rows rejected (200 with errors)
        UUID partialBatch = UUID.randomUUID();
        postBatch(token, CUSTOMER_A, partialBatch.toString(), CURRENCY, TIMEZONE, rows(
                row("111", "222", validDay, 100, 10, "5.00"),
                row("111", "222", validDay, 100, 10, "5.00"),          // duplicate row in batch
                row("111", "222", futureDay, 1, 1, "1.00"),            // date beyond today+1
                row("bad id!", "222", validDay, 1, 1, "1.00"),          // invalid campaign id
                row("111", "222", validDay, 1, 1, "-2.00")))            // negative cost
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(1))
                .andExpect(jsonPath("$.rejected").value(4))
                .andExpect(jsonPath("$.upserted").value(1))
                .andExpect(jsonPath("$.errors.length()").value(4));
        assertEquals(1, count("SELECT COUNT(*) FROM google_ads_daily_metrics WHERE workspace_id = ?", ws));
        assertEquals("FRESH", stringQuery("SELECT status FROM data_sync_state WHERE workspace_id = ?", ws));
        assertEquals(0, count("SELECT consecutive_failures FROM data_sync_state WHERE workspace_id = ?", ws));
        assertEquals(4, count("SELECT rejected_count FROM google_ads_metric_batches WHERE workspace_id = ? AND batch_id = ?", ws, partialBatch));
        assertTrue(count("SELECT COUNT(*) FROM data_quality_events WHERE workspace_id = ? AND code = 'FUTURE_DATE'", ws) >= 1);
        assertTrue(count("SELECT COUNT(*) FROM data_quality_events WHERE workspace_id = ? AND code = 'DUPLICATE_ROW'", ws) >= 1);
        assertTrue(count("SELECT COUNT(*) FROM data_quality_events WHERE workspace_id = ? AND code = 'INVALID_CAMPAIGN_ID'", ws) >= 1);

        // envelope validation: currency / timezone mismatch -> 400 + quality; customer mismatch -> 400
        postBatch(token, CUSTOMER_A, UUID.randomUUID().toString(), "USD", TIMEZONE,
                row("111", "222", validDay, 1, 1, "1.00"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("CURRENCY_MISMATCH"));
        assertTrue(count("SELECT COUNT(*) FROM data_quality_events WHERE workspace_id = ? AND code = 'CURRENCY_MISMATCH'", ws) >= 1);
        postBatch(token, CUSTOMER_A, UUID.randomUUID().toString(), CURRENCY, "UTC",
                row("111", "222", validDay, 1, 1, "1.00"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("TIMEZONE_MISMATCH"));
        assertTrue(count("SELECT COUNT(*) FROM data_quality_events WHERE workspace_id = ? AND code = 'TIMEZONE_MISMATCH'", ws) >= 1);
        postBatch(token, "9999999999", UUID.randomUUID().toString(), CURRENCY, TIMEZONE,
                row("111", "222", validDay, 1, 1, "1.00"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        // missing batchId -> 400
        mockMvc.perform(post(PATH).header(TOKEN_HEADER, token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"" + CUSTOMER_A + "\",\"currency\":\"CNY\",\"timezone\":\"Asia/Shanghai\",\"rows\":[]}"))
                .andExpect(status().isBadRequest());

        // row count limit (> 5000) -> 400 TOO_MANY_ROWS
        StringBuilder manyRows = new StringBuilder();
        for (int i = 0; i < 5001; i++) {
            if (i > 0) {
                manyRows.append(',');
            }
            manyRows.append(row("111", "222", validDay, 0, 0, "0"));
        }
        postBatch(token, CUSTOMER_A, UUID.randomUUID().toString(), CURRENCY, TIMEZONE, manyRows.toString())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("TOO_MANY_ROWS"));

        // oversized body (> 2 MB) -> 413
        String oversized = "{\"batchId\":\"" + UUID.randomUUID() + "\",\"padding\":\"" + "a".repeat(2_200_000) + "\"}";
        mockMvc.perform(post(PATH).header(TOKEN_HEADER, token).contentType(MediaType.APPLICATION_JSON).content(oversized))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.code").value("PAYLOAD_TOO_LARGE"));

        // push disabled account -> 403 INTEGRATION_FORBIDDEN
        String disabledToken = newTokenFor(fixture.workspace(), "5555555555");
        jdbcTemplate.update("UPDATE traffic_source_accounts SET ads_push_enabled = false WHERE external_account_id = '5555555555'");
        postBatch(disabledToken, "5555555555", UUID.randomUUID().toString(), CURRENCY, TIMEZONE,
                row("111", "222", validDay, 1, 1, "1.00"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("INTEGRATION_FORBIDDEN"));

        // same batchId pushed by a second account in the same workspace is independent (idempotency per account)
        String tokenB = newTokenFor(fixture.workspace(), CUSTOMER_B);
        UUID sharedBatch = UUID.randomUUID();
        postBatch(tokenB, CUSTOMER_B, sharedBatch.toString(), CURRENCY, TIMEZONE,
                row("111", "222", validDay, 10, 2, "3.00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(1))
                .andExpect(jsonPath("$.replayed").value(false));
        assertEquals(1, count("SELECT COUNT(*) FROM google_ads_metric_batches WHERE workspace_id = ? AND batch_id = ?", ws, sharedBatch));
        assertEquals(1, count("SELECT COUNT(*) FROM google_ads_daily_metrics WHERE workspace_id = ? AND google_ads_customer_id = ?", ws, CUSTOMER_B));
        // account B has no active mappings: expected cells are the received cells -> COMPLETE after cutoff
        assertEquals("COMPLETE", stringQuery(
                "SELECT state FROM metric_day_state WHERE workspace_id = ? AND report_date = ? AND traffic_source_account_id = "
                        + "(SELECT id FROM traffic_source_accounts WHERE workspace_id = ? AND external_account_id = ?)",
                ws, validDay, ws, CUSTOMER_B));
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private String stringQuery(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, String.class, args);
    }
}
