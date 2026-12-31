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
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@AutoConfigureMockMvc
@Testcontainers
class AnalyticsReportControllerPostgresIntegrationTests {

    private static final String TEST_JWT_KEY_ID = "affiliateos-local-2026";
    private static final String BASE = "/api/v1/workspaces/{workspaceId}/analytics";
    private static final String CUSTOMER_ID = "8562996950";
    private static final LocalDate DAY1 = LocalDate.parse("2026-12-28");
    private static final LocalDate DAY2 = LocalDate.parse("2026-12-29");
    private static final String RANGE_BODY =
            "{\"windowFrom\":\"2026-12-28\",\"windowTo\":\"2026-12-29\"}";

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
    void shouldServeOverviewTimeseriesAndPerformanceFromMaterializedMetrics() throws Exception {
        Workspace workspace = createWorkspace("report-main");
        UUID ws = workspace.getId();
        UserAccount owner = createActiveUser("report-owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount member = createActiveUser("report-member");
        createMembership(member, workspace, "MEMBER");
        Workspace other = createWorkspace("report-other");
        UserAccount otherOwner = createActiveUser("report-other-owner");
        createMembership(otherOwner, other, "OWNER");

        Graph graph = seedGraph(workspace, "ext-1");
        UUID secondCampaign = seedExtraCampaign(ws, graph.offerId(), CUSTOMER_ID, "ext-2", "Second Campaign");
        insertFxRate("USD", "CNY", "7.1", LocalDate.parse("2026-12-01"));
        insertMetric(ws, CUSTOMER_ID, "ext-1", DAY1, 1000, 50, "40.00", "CNY");
        insertConversion(ws, graph.networkAccountId(), "conv-pending", "PENDING", "MATCHED",
                "2.00", "USD", Instant.parse("2026-12-28T10:00:00Z"), false,
                graph.campaignId(), graph.offerId(), DAY1, CUSTOMER_ID);
        insertMetric(ws, CUSTOMER_ID, "ext-1", DAY2, 5000, 230, "160.00", "CNY");
        insertMetric(ws, CUSTOMER_ID, "ext-2", DAY2, 100, 10, "100.00", "CNY");
        insertConversion(ws, graph.networkAccountId(), "conv-approved", "APPROVED", "MATCHED",
                "9.60", "USD", Instant.parse("2026-12-29T10:00:00Z"), false,
                graph.campaignId(), graph.offerId(), DAY2, CUSTOMER_ID);

        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(RANGE_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));

        // ---- overview without currency: byCurrency[] only, top-level totals/kpis empty ----
        mockMvc.perform(get(BASE + "/overview", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-29"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.meta.dateFrom").value("2026-12-28"))
                .andExpect(jsonPath("$.meta.dateTo").value("2026-12-29"))
                .andExpect(jsonPath("$.meta.formulaVersion").value("v2"))
                // recent days (< 92 days) are never FINAL per 词典 v1 FINAL rule (review P1-2)
                .andExpect(jsonPath("$.meta.dataState").value("PROVISIONAL"))
                .andExpect(jsonPath("$.meta.flags.length()").value(0))
                .andExpect(jsonPath("$.meta.freshness.lastRefreshRunId").exists())
                .andExpect(jsonPath("$.meta.freshness.maxMetricDate").value("2026-12-29"))
                .andExpect(jsonPath("$.meta.timezoneNote", containsString("display=UTC")))
                .andExpect(jsonPath("$.meta.disclosure", containsString("不是净利润")))
                .andExpect(jsonPath("$.meta.disclosure", containsString("未含其他成本")))
                .andExpect(jsonPath("$.meta.disclosure", not(containsString("Realized Profit"))))
                .andExpect(jsonPath("$.meta.disclosure", not(containsString("Net profit"))))
                .andExpect(jsonPath("$.totals").doesNotExist())
                .andExpect(jsonPath("$.kpis").doesNotExist())
                .andExpect(jsonPath("$.byCurrency.length()").value(1))
                .andExpect(jsonPath("$.byCurrency[0].currency").value("CNY"))
                .andExpect(jsonPath("$.byCurrency[0].totals.impressions").value(6100))
                .andExpect(jsonPath("$.byCurrency[0].totals.clicks").value(290))
                .andExpect(jsonPath("$.byCurrency[0].totals.cost").value("300.000000"))
                .andExpect(jsonPath("$.byCurrency[0].totals.conversions.approved").value(1))
                .andExpect(jsonPath("$.byCurrency[0].totals.conversions.pending").value(1))
                .andExpect(jsonPath("$.byCurrency[0].totals.conversions.rejected").value(0))
                .andExpect(jsonPath("$.byCurrency[0].totals.conversions.reversed").value(0))
                .andExpect(jsonPath("$.byCurrency[0].totals.commission.approved").value("68.160000"))
                .andExpect(jsonPath("$.byCurrency[0].totals.commission.pending").value("14.200000"))
                .andExpect(jsonPath("$.byCurrency[0].totals.unmatched.conversions").value(0))
                .andExpect(jsonPath("$.byCurrency[0].totals.unmatched.commission").value("0.000000"))
                .andExpect(jsonPath("$.byCurrency[0].kpis.ctr").value("0.047541"))
                .andExpect(jsonPath("$.byCurrency[0].kpis.cvr").value("0.003448"))
                .andExpect(jsonPath("$.byCurrency[0].kpis.cpa").value("300.000000"))
                .andExpect(jsonPath("$.byCurrency[0].kpis.epc").value("0.235034"))
                .andExpect(jsonPath("$.byCurrency[0].kpis.roas").value("0.227200"))
                .andExpect(jsonPath("$.byCurrency[0].kpis.roi").value("-0.772800"))
                .andExpect(jsonPath("$.byCurrency[0].kpis.contributionMargin").value("-231.840000"));

        // currency filter (lower-case accepted, normalized to upper-case)
        mockMvc.perform(get(BASE + "/overview", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-29")
                        .param("currency", "cny"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.currency").value("CNY"))
                .andExpect(jsonPath("$.totals.cost").value("300.000000"))
                .andExpect(jsonPath("$.kpis.roas").value("0.227200"))
                .andExpect(jsonPath("$.byCurrency.length()").value(1));

        // currency filter without data: zeros totals, all KPI ratios NULL (zero denominators), UNKNOWN state
        mockMvc.perform(get(BASE + "/overview", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-29")
                        .param("currency", "USD"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.dataState").value("UNKNOWN"))
                .andExpect(jsonPath("$.totals.impressions").value(0))
                .andExpect(jsonPath("$.totals.cost").value("0.000000"))
                .andExpect(jsonPath("$.kpis.ctr").doesNotExist())
                .andExpect(jsonPath("$.kpis.roas").doesNotExist());

        // empty window: no rows -> byCurrency empty, UNKNOWN
        mockMvc.perform(get(BASE + "/overview", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("dateFrom", "2026-12-01")
                        .param("dateTo", "2026-12-02"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.dataState").value("UNKNOWN"))
                .andExpect(jsonPath("$.byCurrency.length()").value(0));

        // ---- timeseries ----
        mockMvc.perform(get(BASE + "/timeseries", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("metric", "clicks")
                        .param("groupBy", "day")
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-29"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.meta.formulaVersion").value("v2"))
                .andExpect(jsonPath("$.points.length()").value(2))
                .andExpect(jsonPath("$.points[0].bucketStart").value("2026-12-28"))
                .andExpect(jsonPath("$.points[0].bucketEnd").value("2026-12-28"))
                .andExpect(jsonPath("$.points[0].value").value(50))
                .andExpect(jsonPath("$.points[0].currency").value("CNY"))
                .andExpect(jsonPath("$.points[1].bucketStart").value("2026-12-29"))
                .andExpect(jsonPath("$.points[1].value").value(240));

        mockMvc.perform(get(BASE + "/timeseries", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("metric", "roas")
                        .param("groupBy", "month")
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-29"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.points.length()").value(1))
                .andExpect(jsonPath("$.points[0].bucketStart").value("2026-12-01"))
                .andExpect(jsonPath("$.points[0].bucketEnd").value("2026-12-31"))
                .andExpect(jsonPath("$.points[0].value").value("0.227200"));

        mockMvc.perform(get(BASE + "/timeseries", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("metric", "commission_approved")
                        .param("groupBy", "week")
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-29"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.points.length()").value(1))
                .andExpect(jsonPath("$.points[0].bucketStart").value("2026-12-28"))
                .andExpect(jsonPath("$.points[0].bucketEnd").value("2027-01-03"))
                .andExpect(jsonPath("$.points[0].value").value("68.160000"));

        mockMvc.perform(get(BASE + "/timeseries", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("metric", "cost")
                        .param("groupBy", "day")
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-29")
                        .param("campaignId", graph.campaignId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.points.length()").value(2))
                .andExpect(jsonPath("$.points[0].value").value("40.000000"))
                .andExpect(jsonPath("$.points[1].value").value("160.000000"));

        // ---- performance ----
        mockMvc.perform(get(BASE + "/performance", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("groupBy", "campaign")
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-29"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.rows.length()").value(2))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.rows[0].key.id").value(graph.campaignId().toString()))
                .andExpect(jsonPath("$.rows[0].key.label").value("Integration Campaign"))
                .andExpect(jsonPath("$.rows[0].key.type").value("CAMPAIGN"))
                .andExpect(jsonPath("$.rows[0].currency").value("CNY"))
                .andExpect(jsonPath("$.rows[0].measures.impressions").value(6000))
                .andExpect(jsonPath("$.rows[0].measures.clicks").value(280))
                .andExpect(jsonPath("$.rows[0].measures.cost").value("200.000000"))
                .andExpect(jsonPath("$.rows[0].measures.conversions.approved").value(1))
                .andExpect(jsonPath("$.rows[0].measures.commission.approved").value("68.160000"))
                .andExpect(jsonPath("$.rows[0].kpis.roas").value("0.340800"))
                .andExpect(jsonPath("$.rows[1].key.id").value(secondCampaign.toString()))
                .andExpect(jsonPath("$.rows[1].key.label").value("Second Campaign"))
                .andExpect(jsonPath("$.rows[1].measures.cost").value("100.000000"));
        mockMvc.perform(get(BASE + "/performance", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("groupBy", "campaign")
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-29")
                        .param("sortBy", "cost")
                        .param("desc", "false")
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(1))
                .andExpect(jsonPath("$.rows[0].key.id").value(secondCampaign.toString()))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2));
        mockMvc.perform(get(BASE + "/performance", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("groupBy", "offer")
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-29"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(1))
                .andExpect(jsonPath("$.rows[0].key.id").value(graph.offerId().toString()))
                .andExpect(jsonPath("$.rows[0].key.label").value("Patchology Offer"))
                .andExpect(jsonPath("$.rows[0].key.type").value("OFFER"));
        mockMvc.perform(get(BASE + "/performance", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("groupBy", "channel")
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-29"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(1))
                .andExpect(jsonPath("$.rows[0].key.id").value("GOOGLE_ADS"))
                .andExpect(jsonPath("$.rows[0].key.type").value("CHANNEL"));
        mockMvc.perform(get(BASE + "/performance", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("groupBy", "content")
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-29"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(1))
                .andExpect(jsonPath("$.rows[0].key.id").doesNotExist())
                .andExpect(jsonPath("$.rows[0].key.type").value("CONTENT"));
        mockMvc.perform(get(BASE + "/performance", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("groupBy", "campaign")
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-29")
                        .param("status", "converted"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(1))
                .andExpect(jsonPath("$.rows[0].key.id").value(graph.campaignId().toString()));

        // ---- permissions / auth / validation ----
        mockMvc.perform(get(BASE + "/overview", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-29"))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(get(BASE + "/overview", ws))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mockMvc.perform(get(BASE + "/overview", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(otherOwner)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(BASE + "/timeseries", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .param("metric", "clicks")
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-29"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(BASE + "/performance", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .param("groupBy", "campaign")
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-29"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get(BASE + "/overview", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("dateFrom", "2026-12-28"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE + "/overview", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("dateFrom", "2026-12-29")
                        .param("dateTo", "2026-12-28"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE + "/overview", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("dateFrom", "2025-01-01")
                        .param("dateTo", "2026-12-29"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE + "/overview", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-29")
                        .param("currency", "US"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE + "/timeseries", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("metric", "bogus")
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-29"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE + "/timeseries", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("metric", "clicks")
                        .param("groupBy", "year")
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-29"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE + "/performance", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-29"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE + "/performance", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("groupBy", "campaign")
                        .param("sortBy", "bogus")
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-29"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE + "/performance", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("groupBy", "campaign")
                        .param("status", "bogus")
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-29"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE + "/performance", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("groupBy", "campaign")
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-29")
                        .param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void shouldDiscloseProvisionalDataWhenFxIsMissing() throws Exception {
        Workspace workspace = createWorkspace("report-missing-fx");
        UUID ws = workspace.getId();
        UserAccount owner = createActiveUser("fx-owner");
        createMembership(owner, workspace, "OWNER");
        Graph graph = seedGraph(workspace, "ext-fx");
        insertMetric(ws, CUSTOMER_ID, "ext-fx", DAY2, 1000, 10, "50.00", "CNY");
        // EUR has no EUR->CNY rate in this test container: normalization is unknown
        insertConversion(ws, graph.networkAccountId(), "conv-eur", "APPROVED", "MATCHED",
                "5.00", "EUR", Instant.parse("2026-12-29T10:00:00Z"), false,
                graph.campaignId(), graph.offerId(), DAY2, CUSTOMER_ID);

        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"2026-12-29\",\"windowTo\":\"2026-12-29\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));

        mockMvc.perform(get(BASE + "/overview", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("dateFrom", "2026-12-29")
                        .param("dateTo", "2026-12-29")
                        .param("currency", "CNY"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.dataState").value("PROVISIONAL"))
                .andExpect(jsonPath("$.meta.flags[0]").value("FX_MISSING"))
                .andExpect(jsonPath("$.meta.disclosure", containsString("未含 FX")))
                .andExpect(jsonPath("$.meta.disclosure", containsString("不是净利润")))
                .andExpect(jsonPath("$.meta.disclosure", not(containsString("Realized Profit"))))
                .andExpect(jsonPath("$.totals.commission.approved").value("0.000000"))
                .andExpect(jsonPath("$.totals.conversions.approved").value(1))
                .andExpect(jsonPath("$.kpis.cvr").value("0.100000"))
                .andExpect(jsonPath("$.kpis.cpa").value("50.000000"))
                .andExpect(jsonPath("$.kpis.epc").doesNotExist())
                .andExpect(jsonPath("$.kpis.roas").doesNotExist())
                .andExpect(jsonPath("$.kpis.roi").doesNotExist())
                .andExpect(jsonPath("$.kpis.contributionMargin").doesNotExist());

        mockMvc.perform(get(BASE + "/timeseries", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("metric", "roas")
                        .param("dateFrom", "2026-12-29")
                        .param("dateTo", "2026-12-29"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.points.length()").value(1))
                .andExpect(jsonPath("$.points[0].value").doesNotExist());
        mockMvc.perform(get(BASE + "/performance", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("groupBy", "campaign")
                        .param("dateFrom", "2026-12-29")
                        .param("dateTo", "2026-12-29"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(1))
                .andExpect(jsonPath("$.rows[0].kpis.roas").doesNotExist())
                .andExpect(jsonPath("$.rows[0].kpis.contributionMargin").doesNotExist())
                .andExpect(jsonPath("$.meta.dataState").value("PROVISIONAL"))
                .andExpect(jsonPath("$.meta.flags[0]").value("FX_MISSING"));
        mockMvc.perform(get(BASE + "/timeseries", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("metric", "commission_approved")
                        .param("dateFrom", "2026-12-29")
                        .param("dateTo", "2026-12-29"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.dataState").value("PROVISIONAL"))
                .andExpect(jsonPath("$.meta.flags[0]").value("FX_MISSING"));
    }

    @Test
    void shouldApplyFinalDataStateRulesWithDayStateCutoffAndPending() throws Exception {
        Workspace workspace = createWorkspace("report-final");
        UUID ws = workspace.getId();
        UserAccount owner = createActiveUser("final-owner");
        createMembership(owner, workspace, "OWNER");
        Graph graph = seedGraph(workspace, "ext-old");
        LocalDate oldDay1 = LocalDate.now(ZoneOffset.UTC).minusDays(100);
        LocalDate oldDay2 = oldDay1.plusDays(1);
        insertFxRate("USD", "CNY", "7.1", oldDay1.minusDays(10));
        insertMetric(ws, CUSTOMER_ID, "ext-old", oldDay1, 1000, 100, "80.00", "CNY");
        insertMetric(ws, CUSTOMER_ID, "ext-old", oldDay2, 500, 50, "40.00", "CNY");
        insertConversion(ws, graph.networkAccountId(), "conv-old-approved", "APPROVED", "MATCHED",
                "9.60", "USD", Instant.parse(oldDay1 + "T10:00:00Z"), false,
                graph.campaignId(), graph.offerId(), oldDay1, CUSTOMER_ID);

        String oldWindow = "{\"windowFrom\":\"" + oldDay1 + "\",\"windowTo\":\"" + oldDay2 + "\"}";
        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(oldWindow))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));

        // old days + no flags + no pending, but no metric_day_state rows: not FINAL yet
        mockMvc.perform(get(BASE + "/overview", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("dateFrom", oldDay1.toString())
                        .param("dateTo", oldDay2.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.flags.length()").value(0))
                .andExpect(jsonPath("$.meta.dataState").value("PROVISIONAL"));

        // every data day COMPLETE -> FINAL
        insertDayState(ws, oldDay1, "COMPLETE");
        insertDayState(ws, oldDay2, "COMPLETE");
        mockMvc.perform(get(BASE + "/overview", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("dateFrom", oldDay1.toString())
                        .param("dateTo", oldDay2.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.dataState").value("FINAL"))
                .andExpect(jsonPath("$.meta.disclosure", containsString("数据状态：FINAL")))
                .andExpect(jsonPath("$.meta.freshness.maxMetricDate").value(oldDay2.toString()));
        mockMvc.perform(get(BASE + "/performance", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("groupBy", "campaign")
                        .param("dateFrom", oldDay1.toString())
                        .param("dateTo", oldDay2.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.dataState").value("FINAL"));

        // only one of two data days COMPLETE -> PARTIAL
        jdbcTemplate.update(
                "UPDATE metric_day_state SET state = 'PARTIAL' WHERE workspace_id = ? AND report_date = ?",
                ws, oldDay2);
        mockMvc.perform(get(BASE + "/overview", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("dateFrom", oldDay1.toString())
                        .param("dateTo", oldDay2.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.dataState").value("PARTIAL"));

        // pending conversion in the window -> PROVISIONAL even with COMPLETE days
        jdbcTemplate.update(
                "UPDATE metric_day_state SET state = 'COMPLETE' WHERE workspace_id = ? AND report_date = ?",
                ws, oldDay2);
        insertConversion(ws, graph.networkAccountId(), "conv-old-pending", "PENDING", "MATCHED",
                "1.00", "USD", Instant.parse(oldDay1 + "T11:00:00Z"), false,
                graph.campaignId(), graph.offerId(), oldDay1, CUSTOMER_ID);
        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(oldWindow))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
        mockMvc.perform(get(BASE + "/overview", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("dateFrom", oldDay1.toString())
                        .param("dateTo", oldDay2.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.flags.length()").value(0))
                .andExpect(jsonPath("$.meta.dataState").value("PROVISIONAL"))
                .andExpect(jsonPath("$.byCurrency[0].totals.conversions.pending").value(1));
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
        UUID campaignId = seedExtraCampaign(ws, offerId, CUSTOMER_ID, externalCampaignId, "Integration Campaign");
        jdbcTemplate.update(
                "INSERT INTO traffic_source_accounts (workspace_id, traffic_source, external_account_id, name, currency, timezone) "
                        + "VALUES (?, 'GOOGLE_ADS', ?, 'Google Ads Main', 'CNY', 'Asia/Shanghai')",
                ws, CUSTOMER_ID);
        return new Graph(networkAccountId, offerId, campaignId);
    }

    private UUID seedExtraCampaign(
            UUID workspaceId,
            UUID offerId,
            String customerId,
            String externalCampaignId,
            String name
    ) {
        UUID campaignId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO campaigns (id, workspace_id, traffic_source_id, offer_id, name, code, country) "
                        + "VALUES (?, ?, (SELECT id FROM traffic_sources WHERE code = 'GOOGLE_ADS'), ?, ?, ?, 'US')",
                campaignId, workspaceId, offerId, name,
                "c" + UUID.randomUUID().toString().replace("-", "").substring(0, 12));
        jdbcTemplate.update(
                "INSERT INTO campaign_ad_mappings (workspace_id, traffic_source, external_account_id, external_campaign_id, campaign_id, offer_id, country) "
                        + "VALUES (?, 'GOOGLE_ADS', ?, ?, ?, ?, 'US')",
                workspaceId, customerId, externalCampaignId, campaignId, offerId);
        return campaignId;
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

    private void insertDayState(UUID workspaceId, LocalDate day, String state) {
        UUID accountId = jdbcTemplate.queryForObject(
                "SELECT id FROM traffic_source_accounts WHERE workspace_id = ? AND traffic_source = 'GOOGLE_ADS' "
                        + "AND external_account_id = ?",
                UUID.class, workspaceId, CUSTOMER_ID);
        jdbcTemplate.update(
                "INSERT INTO metric_day_state (workspace_id, traffic_source, traffic_source_account_id, report_date, cutoff_at, state) "
                        + "VALUES (?, 'GOOGLE_ADS', ?, ?, now(), ?)",
                workspaceId, accountId, day, state);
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
                Path directory = Files.createTempDirectory("affiliateos-analytics-report-jwt-");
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
