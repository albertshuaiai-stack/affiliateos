package com.affiliateos.backend.analytics.web;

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
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "management.health.redis.enabled=false",
        "affiliateos.analytics.freshness.cost-stale-seconds=-1"
})
@AutoConfigureMockMvc
@Testcontainers
class AnalyticsAnomalyControllerPostgresIntegrationTests {

    private static final String TEST_JWT_KEY_ID = "affiliateos-local-2026";
    private static final String BASE = "/api/v1/workspaces/{workspaceId}/analytics";
    private static final String CUSTOMER_ID = "8562996950";
    private static final LocalDate DAY_1 = LocalDate.parse("2026-12-20");
    private static final LocalDate DAY_5 = LocalDate.parse("2026-12-24");
    private static final LocalDate DAY_DROP = LocalDate.parse("2026-12-25");
    private static final LocalDate DAY_FX = LocalDate.parse("2026-12-26");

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
    void shouldDetectAnomaliesOnRefreshAndManageTheirStates() throws Exception {
        Workspace workspace = createWorkspace("anomaly-main");
        UUID ws = workspace.getId();
        UserAccount owner = createActiveUser("anomaly-owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount member = createActiveUser("anomaly-member");
        createMembership(member, workspace, "MEMBER");
        Workspace other = createWorkspace("anomaly-other");
        UserAccount otherOwner = createActiveUser("anomaly-other-owner");
        createMembership(otherOwner, other, "OWNER");

        Graph graph = seedGraph(workspace, "ext-a");
        insertFxRate("USD", "CNY", "7.1", LocalDate.parse("2026-12-01"));
        for (LocalDate day = DAY_1; !day.isAfter(DAY_5); day = day.plusDays(1)) {
            insertMetric(ws, CUSTOMER_ID, "ext-a", day, 1000, 50, "100.00", "CNY");
            insertConversion(ws, graph.networkAccountId(), "base-" + day, "APPROVED", "MATCHED",
                    "10.00", "USD", Instant.parse(day + "T10:00:00Z"), false,
                    graph.campaignId(), graph.offerId(), day, CUSTOMER_ID);
        }
        // day of anomalies: cost 3x baseline, zero approved conversions with 600 clicks
        insertMetric(ws, CUSTOMER_ID, "ext-a", DAY_DROP, 5000, 600, "300.00", "CNY");
        // following day: cost normal, approved conversion in EUR without an EUR->CNY rate
        insertMetric(ws, CUSTOMER_ID, "ext-a", DAY_FX, 1000, 10, "100.00", "CNY");
        insertConversion(ws, graph.networkAccountId(), "fx-eur", "APPROVED", "MATCHED",
                "5.00", "EUR", Instant.parse(DAY_FX + "T10:00:00Z"), false,
                graph.campaignId(), graph.offerId(), DAY_FX, CUSTOMER_ID);

        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"2026-12-20\",\"windowTo\":\"2026-12-26\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));

        // rule counts (anomaly evaluation runs after each refreshed day)
        assertEquals(2, count("SELECT COUNT(*) FROM metric_anomalies WHERE workspace_id = ? AND rule_code = 'REVENUE_DROP'", ws));
        assertEquals(1, count("SELECT COUNT(*) FROM metric_anomalies WHERE workspace_id = ? AND rule_code = 'SPEND_SPIKE'", ws));
        assertEquals(1, count("SELECT COUNT(*) FROM metric_anomalies WHERE workspace_id = ? AND rule_code = 'ZERO_CONVERSION'", ws));
        assertEquals(1, count("SELECT COUNT(*) FROM metric_anomalies WHERE workspace_id = ? AND rule_code = 'MISSING_FX'", ws));
        assertEquals(7, count("SELECT COUNT(*) FROM metric_anomalies WHERE workspace_id = ? AND rule_code = 'STALE_SOURCE'", ws));
        assertEquals(12, count("SELECT COUNT(*) FROM metric_anomalies WHERE workspace_id = ?", ws));
        // baseline days have fewer than 3 prior days with data: no revenue drop / spend spike findings
        assertEquals(0, count(
                "SELECT COUNT(*) FROM metric_anomalies WHERE workspace_id = ? AND metric_date BETWEEN ? AND ? "
                        + "AND rule_code IN ('REVENUE_DROP','SPEND_SPIKE')", ws, DAY_1, DAY_5));

        // ---- GET /anomalies: filters, ordering, 6-digit strings ----
        mockMvc.perform(get(BASE + "/anomalies", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("ruleCode", "REVENUE_DROP")
                        .param("status", "OPEN")
                        .param("dateFrom", "2026-12-25")
                        .param("dateTo", "2026-12-26"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].ruleCode").value("REVENUE_DROP"))
                .andExpect(jsonPath("$.content[0].metricCode").value("commission_approved"))
                .andExpect(jsonPath("$.content[0].metricDate").value("2026-12-26"))
                .andExpect(jsonPath("$.content[0].scopeKey").value("currency:CNY"))
                .andExpect(jsonPath("$.content[0].currency").value("CNY"))
                .andExpect(jsonPath("$.content[0].observedValue").value("0.000000"))
                .andExpect(jsonPath("$.content[0].baselineValue").value("59.166667"))
                .andExpect(jsonPath("$.content[0].deviationRatio").value("1.000000"))
                .andExpect(jsonPath("$.content[0].severity").value("HIGH"))
                .andExpect(jsonPath("$.content[0].status").value("OPEN"));

        mockMvc.perform(get(BASE + "/anomalies", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("ruleCode", "SPEND_SPIKE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].metricDate").value("2026-12-25"))
                .andExpect(jsonPath("$.content[0].metricCode").value("cost_amount"))
                .andExpect(jsonPath("$.content[0].observedValue").value("300.000000"))
                .andExpect(jsonPath("$.content[0].baselineValue").value("100.000000"))
                .andExpect(jsonPath("$.content[0].deviationRatio").value("2.000000"))
                .andExpect(jsonPath("$.content[0].severity").value("HIGH"));

        mockMvc.perform(get(BASE + "/anomalies", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("ruleCode", "ZERO_CONVERSION"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].metricDate").value("2026-12-25"))
                .andExpect(jsonPath("$.content[0].metricCode").value("conversions_approved"))
                .andExpect(jsonPath("$.content[0].observedValue").value("0.000000"))
                .andExpect(jsonPath("$.content[0].baselineValue").doesNotExist())
                .andExpect(jsonPath("$.content[0].deviationRatio").doesNotExist())
                .andExpect(jsonPath("$.content[0].severity").value("HIGH"))
                .andExpect(jsonPath("$.content[0].scope.clicks").value(600));

        mockMvc.perform(get(BASE + "/anomalies", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("ruleCode", "MISSING_FX"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].metricDate").value("2026-12-26"))
                .andExpect(jsonPath("$.content[0].severity").value("HIGH"));

        mockMvc.perform(get(BASE + "/anomalies", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("ruleCode", "STALE_SOURCE")
                        .param("dateFrom", "2026-12-20")
                        .param("dateTo", "2026-12-26"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(7))
                .andExpect(jsonPath("$.content[0].scopeKey").value(""))
                .andExpect(jsonPath("$.content[0].metricCode").value("cost_amount"))
                .andExpect(jsonPath("$.content[0].severity").value("MEDIUM"));

        mockMvc.perform(get(BASE + "/anomalies", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("page", "0")
                        .param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(5))
                .andExpect(jsonPath("$.totalElements").value(12))
                .andExpect(jsonPath("$.totalPages").value(3));
        mockMvc.perform(get(BASE + "/anomalies", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("metricCode", "commission_approved"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3));

        // ---- state machine ----
        UUID dropId = anomalyId(ws, "REVENUE_DROP", "commission_approved", DAY_DROP);
        mockMvc.perform(post(BASE + "/anomalies/" + dropId + "/acknowledge", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"checking with affiliate\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("ACKNOWLEDGED"))
                .andExpect(jsonPath("$.acknowledgedBy").value(owner.getId().toString()))
                .andExpect(jsonPath("$.acknowledgedAt").exists())
                .andExpect(jsonPath("$.note").value("checking with affiliate"));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'ANALYTICS_ANOMALY_ACKNOWLEDGED' "
                        + "AND resource_type = 'ANALYTICS_ANOMALY' AND resource_id = ?", ws, dropId.toString()));
        mockMvc.perform(post(BASE + "/anomalies/" + dropId + "/acknowledge", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_ANALYTICS_STATE"));
        mockMvc.perform(post(BASE + "/anomalies/" + dropId + "/resolve", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"fixed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.resolvedBy").value(owner.getId().toString()));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'ANALYTICS_ANOMALY_RESOLVED' "
                        + "AND resource_id = ?", ws, dropId.toString()));
        mockMvc.perform(post(BASE + "/anomalies/" + dropId + "/resolve", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_ANALYTICS_STATE"));
        mockMvc.perform(post(BASE + "/anomalies/" + dropId + "/dismiss", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_ANALYTICS_STATE"));

        // dismiss straight from OPEN
        UUID spikeId = anomalyId(ws, "SPEND_SPIKE", "cost_amount", DAY_DROP);
        mockMvc.perform(post(BASE + "/anomalies/" + spikeId + "/dismiss", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"known promo\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISMISSED"))
                .andExpect(jsonPath("$.resolvedBy").value(owner.getId().toString()));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'ANALYTICS_ANOMALY_DISMISSED' "
                        + "AND resource_id = ?", ws, spikeId.toString()));
        mockMvc.perform(post(BASE + "/anomalies/" + spikeId + "/resolve", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_ANALYTICS_STATE"));

        // resolve straight from OPEN (design only rejects terminal rows on resolve)
        UUID fxId = anomalyId(ws, "MISSING_FX", "commission_approved", DAY_FX);
        mockMvc.perform(post(BASE + "/anomalies/" + fxId + "/resolve", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESOLVED"))
                .andExpect(jsonPath("$.acknowledgedBy").doesNotExist())
                .andExpect(jsonPath("$.resolvedBy").value(owner.getId().toString()));

        // acknowledge without a body keeps the note empty
        UUID zeroId = anomalyId(ws, "ZERO_CONVERSION", "conversions_approved", DAY_DROP);
        mockMvc.perform(post(BASE + "/anomalies/" + zeroId + "/acknowledge", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACKNOWLEDGED"))
                .andExpect(jsonPath("$.note").doesNotExist());

        // ---- re-evaluation: terminal findings reappear as new rows; ACKNOWLEDGED is updated in place ----
        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"2026-12-25\",\"windowTo\":\"2026-12-25\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
        assertEquals(2, count(
                "SELECT COUNT(*) FROM metric_anomalies WHERE workspace_id = ? AND rule_code = 'REVENUE_DROP' AND metric_date = ?",
                ws, DAY_DROP));
        assertEquals(2, count(
                "SELECT COUNT(*) FROM metric_anomalies WHERE workspace_id = ? AND rule_code = 'SPEND_SPIKE' AND metric_date = ?",
                ws, DAY_DROP));
        assertEquals("ACKNOWLEDGED", jdbcTemplate.queryForObject(
                "SELECT status FROM metric_anomalies WHERE workspace_id = ? AND rule_code = 'ZERO_CONVERSION' AND metric_date = ?",
                String.class, ws, DAY_DROP));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM metric_anomalies WHERE workspace_id = ? AND rule_code = 'ZERO_CONVERSION' AND metric_date = ?",
                ws, DAY_DROP));

        // ---- permissions / cross-workspace / validation ----
        mockMvc.perform(get(BASE + "/anomalies", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(post(BASE + "/anomalies/" + zeroId + "/resolve", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(BASE + "/anomalies", ws))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mockMvc.perform(get(BASE + "/anomalies", other.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(otherOwner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(post(BASE + "/anomalies/" + zeroId + "/acknowledge", other.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(otherOwner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ANALYTICS_ANOMALY_NOT_FOUND"));
        mockMvc.perform(post(BASE + "/anomalies/" + UUID.randomUUID() + "/acknowledge", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ANALYTICS_ANOMALY_NOT_FOUND"));
        mockMvc.perform(get(BASE + "/anomalies", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("status", "BOGUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE + "/anomalies", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("dateFrom", "2026-12-25"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE + "/anomalies", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("ruleCode", "bad code!"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE + "/anomalies", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(post(BASE + "/anomalies/" + dropId + "/acknowledge", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"" + "x".repeat(501) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    private record Graph(UUID networkAccountId, UUID offerId, UUID campaignId) {
    }

    private Graph seedGraph(Workspace workspace, String externalCampaignId) {
        UUID ws = workspace.getId();
        UUID networkAccountId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO network_accounts (id, workspace_id, network_id, label) "
                        + "VALUES (?, ?, (SELECT id FROM affiliate_networks WHERE code = 'bonusarrive'), ?)",
                networkAccountId, ws, "BonusArrive " + externalCampaignId);
        UUID programId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO programs (id, workspace_id, network_account_id, name) VALUES (?, ?, ?, 'Patchology')",
                programId, ws, networkAccountId);
        UUID offerId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO offers (id, workspace_id, program_id, name, landing_url, tracking_url, currency) "
                        + "VALUES (?, ?, ?, 'Patchology Offer', 'https://example.test/landing', 'https://example.test/track?ad=1', 'USD')",
                offerId, ws, programId);
        UUID campaignId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO campaigns (id, workspace_id, traffic_source_id, offer_id, name, code, country) "
                        + "VALUES (?, ?, (SELECT id FROM traffic_sources WHERE code = 'GOOGLE_ADS'), ?, 'Anomaly Campaign', ?, 'US')",
                campaignId, ws, offerId, "c" + UUID.randomUUID().toString().replace("-", "").substring(0, 12));
        jdbcTemplate.update(
                "INSERT INTO traffic_source_accounts (workspace_id, traffic_source, external_account_id, name, currency, timezone) "
                        + "VALUES (?, 'GOOGLE_ADS', ?, 'Google Ads Main', 'CNY', 'Asia/Shanghai')",
                ws, CUSTOMER_ID);
        jdbcTemplate.update(
                "INSERT INTO campaign_ad_mappings (workspace_id, traffic_source, external_account_id, external_campaign_id, campaign_id, offer_id, country) "
                        + "VALUES (?, 'GOOGLE_ADS', ?, ?, ?, ?, 'US')",
                ws, CUSTOMER_ID, externalCampaignId, campaignId, offerId);
        return new Graph(networkAccountId, offerId, campaignId);
    }

    private void insertMetric(
            UUID workspaceId,
            String customerId,
            String externalCampaignId,
            LocalDate day,
            long impressions,
            long clicks,
            String cost,
            String currency
    ) {
        jdbcTemplate.update(
                "INSERT INTO google_ads_daily_metrics (workspace_id, google_ads_customer_id, google_ads_campaign_id, "
                        + "report_date, impressions, clicks, cost, currency) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                workspaceId, customerId, externalCampaignId, day, impressions, clicks, new BigDecimal(cost), currency);
    }

    private void insertConversion(
            UUID workspaceId,
            UUID networkAccountId,
            String externalConversionId,
            String status,
            String matchStatus,
            String commission,
            String commissionCurrency,
            Instant conversionTime,
            boolean isTest,
            UUID campaignId,
            UUID offerId,
            LocalDate localDate,
            String externalAccountId
    ) {
        jdbcTemplate.update(
                "INSERT INTO conversions (workspace_id, network_account_id, external_conversion_id, status, match_status, "
                        + "commission_amount, commission_currency, conversion_time, is_test, campaign_id, offer_id, "
                        + "campaign_local_date, external_account_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                workspaceId, networkAccountId, externalConversionId, status, matchStatus,
                new BigDecimal(commission), commissionCurrency, Timestamp.from(conversionTime), isTest,
                campaignId, offerId, localDate, externalAccountId);
    }

    private void insertFxRate(String base, String quote, String rate, LocalDate effectiveFrom) {
        jdbcTemplate.update(
                "INSERT INTO fx_rates (base_currency, quote_currency, rate, effective_from, version, fetched_at, source) "
                        + "VALUES (?, ?, ?, ?, 1, now(), 'MANUAL') "
                        + "ON CONFLICT (base_currency, quote_currency, effective_from, version) DO NOTHING",
                base, quote, new BigDecimal(rate), effectiveFrom);
    }

    private UUID anomalyId(UUID workspaceId, String ruleCode, String metricCode, LocalDate metricDate) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM metric_anomalies WHERE workspace_id = ? AND rule_code = ? AND metric_code = ? "
                        + "AND metric_date = ? ORDER BY detected_at DESC, id DESC LIMIT 1",
                UUID.class, workspaceId, ruleCode, metricCode, metricDate);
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
        return "Bearer " + jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    private Workspace createWorkspace(String prefix) {
        return workspaceRepository.saveAndFlush(
                new Workspace("ANALYTICS " + prefix, prefix + "-" + UUID.randomUUID()));
    }

    private UserAccount createActiveUser(String prefix) {
        UserAccount user = new UserAccount(
                prefix + "-" + UUID.randomUUID() + "@example.test",
                "ANALYTICS " + prefix,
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

    private Integer count(String sql, Object... args) {
        Integer result = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return result == null ? 0 : result;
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
                Path directory = Files.createTempDirectory("affiliateos-analytics-anomaly-jwt-");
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
