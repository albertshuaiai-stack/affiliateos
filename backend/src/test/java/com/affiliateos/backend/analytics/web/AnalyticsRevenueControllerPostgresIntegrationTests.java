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
import java.time.temporal.TemporalAdjusters;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@AutoConfigureMockMvc
@Testcontainers
class AnalyticsRevenueControllerPostgresIntegrationTests {

    private static final String TEST_JWT_KEY_ID = "affiliateos-local-2026";
    private static final String BASE = "/api/v1/workspaces/{workspaceId}/analytics";
    private static final String CUSTOMER_ID = "8562996950";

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
    void shouldMaterializeRevenueMetricsFromCommissionFactsAndServeRevenueApi() throws Exception {
        Workspace workspace = createWorkspace("rev-main");
        UUID ws = workspace.getId();
        UserAccount owner = createActiveUser("rev-owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount member = createActiveUser("rev-member");
        createMembership(member, workspace, "MEMBER");
        Workspace other = createWorkspace("rev-other");
        UserAccount otherOwner = createActiveUser("rev-other-owner");
        createMembership(otherOwner, other, "OWNER");

        Graph graph = seedGraph(workspace);
        UUID offer1 = graph.offerId();
        UUID offer2 = graph.offer2Id();
        UUID campaign1 = graph.campaignId();
        UUID campaign2 = graph.campaign2Id();
        UUID accountId = graph.networkAccountId();
        insertFxRate("USD", "CNY", "7.1", LocalDate.parse("2026-12-01"));
        insertMetric(ws, "ext-1", LocalDate.parse("2026-12-29"), 5000, 230, "160.00");
        insertMetric(ws, "ext-2", LocalDate.parse("2026-12-30"), 1000, 10, "10.00");

        // 4.7 commission facts (current state; one row per conversion)
        UUID convA = seedConversion(ws, graph, "rev-a", "APPROVED", "9.60", "USD", LocalDate.parse("2026-12-29"));
        seedCommission(ws, graph, convA, offer1, campaign1, accountId, "APPROVED", "9.60", "USD", LocalDate.parse("2026-12-29"));
        UUID convB = seedConversion(ws, graph, "rev-b", "PENDING", "4.00", "USD", LocalDate.parse("2026-12-29"));
        seedCommission(ws, graph, convB, offer1, campaign1, accountId, "PENDING", "4.00", "USD", LocalDate.parse("2026-12-29"));
        UUID convC = seedConversion(ws, graph, "rev-c", "APPROVED", "5.00", "USD", LocalDate.parse("2026-12-30"));
        seedCommission(ws, graph, convC, offer2, campaign2, accountId, "APPROVED", "5.00", "USD", LocalDate.parse("2026-12-30"));
        UUID convD = seedConversion(ws, graph, "rev-d", "REVERSED", "3.00", "EUR", LocalDate.parse("2026-12-30"));
        seedCommission(ws, graph, convD, offer1, campaign1, accountId, "REVERSED", "3.00", "EUR", LocalDate.parse("2026-12-30"));

        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"2026-12-28\",\"windowTo\":\"2026-12-30\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
        UUID runId = jdbcTemplate.queryForObject(
                "SELECT id FROM metric_refresh_runs WHERE workspace_id = ? ORDER BY created_at DESC LIMIT 1",
                UUID.class, ws);

        // revenue_metrics materialized for both days: 4 rows (grain date x currency x status x offer x account)
        assertEquals(4, count("SELECT COUNT(*) FROM revenue_metrics WHERE workspace_id = ?", ws));
        assertEquals("9.600000", str(
                "SELECT commission_amount::text FROM revenue_metrics WHERE workspace_id = ? AND metric_date = ? "
                        + "AND currency = 'USD' AND status = 'APPROVED' AND offer_id = ?", ws, LocalDate.parse("2026-12-29"), offer1));
        assertEquals(1, count(
                "SELECT commission_count FROM revenue_metrics WHERE workspace_id = ? AND metric_date = ? "
                        + "AND currency = 'USD' AND status = 'APPROVED' AND offer_id = ?", ws, LocalDate.parse("2026-12-29"), offer1));
        assertEquals("3.000000", str(
                "SELECT commission_amount::text FROM revenue_metrics WHERE workspace_id = ? AND metric_date = ? "
                        + "AND currency = 'EUR' AND status = 'REVERSED'", ws, LocalDate.parse("2026-12-30")));
        assertEquals("v2", str("SELECT formula_version FROM revenue_metrics WHERE workspace_id = ? LIMIT 1", ws));
        assertEquals(runId, jdbcTemplate.queryForObject(
                "SELECT refreshed_by_run_id FROM revenue_metrics WHERE workspace_id = ? LIMIT 1", UUID.class, ws));
        assertEquals(4, count(
                "SELECT COUNT(*) FROM revenue_metrics WHERE workspace_id = ? AND offer_name IS NOT NULL AND network_label IS NOT NULL", ws));

        // recompute is idempotent: same rows, no duplicates
        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"2026-12-29\",\"windowTo\":\"2026-12-30\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
        assertEquals(4, count("SELECT COUNT(*) FROM revenue_metrics WHERE workspace_id = ?", ws));

        // ---- GET /revenue groupBy=day (default) ----
        mockMvc.perform(get(BASE + "/revenue", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-30"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.meta.groupBy").value("day"))
                .andExpect(jsonPath("$.meta.formulaVersion").value("v2"))
                .andExpect(jsonPath("$.meta.disclosure", containsString("不是净利润")))
                .andExpect(jsonPath("$.meta.disclosure", containsString("未含其他成本")))
                .andExpect(jsonPath("$.meta.disclosure", containsString("公式 v2")))
                .andExpect(jsonPath("$.meta.disclosure", containsString("数据状态：")))
                .andExpect(jsonPath("$.meta.disclosure", not(containsString("Realized Profit"))))
                .andExpect(jsonPath("$.meta.disclosure", not(containsString("Net profit"))))
                .andExpect(jsonPath("$.meta.dateFrom").value("2026-12-28"))
                .andExpect(jsonPath("$.meta.dateTo").value("2026-12-30"))
                .andExpect(jsonPath("$.rows.length()").value(3))
                .andExpect(jsonPath("$.rows[0].bucketKey").value("2026-12-29"))
                .andExpect(jsonPath("$.rows[0].currency").value("USD"))
                .andExpect(jsonPath("$.rows[0].commissionAmount").value("13.600000"))
                .andExpect(jsonPath("$.rows[0].count").value(2))
                .andExpect(jsonPath("$.rows[1].bucketKey").value("2026-12-30"))
                .andExpect(jsonPath("$.rows[1].currency").value("EUR"))
                .andExpect(jsonPath("$.rows[1].commissionAmount").value("3.000000"))
                .andExpect(jsonPath("$.rows[2].bucketKey").value("2026-12-30"))
                .andExpect(jsonPath("$.rows[2].currency").value("USD"))
                .andExpect(jsonPath("$.rows[2].commissionAmount").value("5.000000"))
                .andExpect(jsonPath("$.totals.byCurrency[0].currency").value("EUR"))
                .andExpect(jsonPath("$.totals.byCurrency[0].commissionAmount").value("3.000000"))
                .andExpect(jsonPath("$.totals.byCurrency[1].currency").value("USD"))
                .andExpect(jsonPath("$.totals.byCurrency[1].commissionAmount").value("18.600000"))
                .andExpect(jsonPath("$.totals.byCurrency[1].count").value(3))
                .andExpect(jsonPath("$.forecast").doesNotExist());

        // groupBy=offer with currency=USD: labels snapshotted from offers
        mockMvc.perform(get(BASE + "/revenue", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("groupBy", "offer")
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-30")
                        .param("currency", "usd"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(2))
                .andExpect(jsonPath("$.rows[*].commissionAmount", containsInAnyOrder("13.600000", "5.000000")))
                .andExpect(jsonPath("$.rows[*].label", containsInAnyOrder("Offer One", "Offer Two")));

        // groupBy=network
        mockMvc.perform(get(BASE + "/revenue", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("groupBy", "network")
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-30")
                        .param("currency", "USD"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(1))
                .andExpect(jsonPath("$.rows[0].bucketKey").value(accountId.toString()))
                .andExpect(jsonPath("$.rows[0].label").value("BonusArrive Account"))
                .andExpect(jsonPath("$.rows[0].commissionAmount").value("18.600000"))
                .andExpect(jsonPath("$.rows[0].count").value(3));

        // groupBy=status (ordered by status)
        mockMvc.perform(get(BASE + "/revenue", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("groupBy", "status")
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-30"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(3))
                .andExpect(jsonPath("$.rows[0].bucketKey").value("APPROVED"))
                .andExpect(jsonPath("$.rows[0].status").value("APPROVED"))
                .andExpect(jsonPath("$.rows[0].commissionAmount").value("14.600000"))
                .andExpect(jsonPath("$.rows[0].count").value(2))
                .andExpect(jsonPath("$.rows[1].bucketKey").value("PENDING"))
                .andExpect(jsonPath("$.rows[1].commissionAmount").value("4.000000"))
                .andExpect(jsonPath("$.rows[2].bucketKey").value("REVERSED"))
                .andExpect(jsonPath("$.rows[2].currency").value("EUR"));

        // status filter
        mockMvc.perform(get(BASE + "/revenue", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-30")
                        .param("status", "APPROVED")
                        .param("currency", "USD"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(2))
                .andExpect(jsonPath("$.totals.byCurrency.length()").value(1))
                .andExpect(jsonPath("$.totals.byCurrency[0].commissionAmount").value("14.600000"))
                .andExpect(jsonPath("$.totals.byCurrency[0].count").value(2));

        // ---- permissions / tenant / validation ----
        mockMvc.perform(get(BASE + "/revenue", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-30"))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(get(BASE + "/revenue", ws)
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-30"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mockMvc.perform(get(BASE + "/revenue", other.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(otherOwner))
                        .param("dateFrom", "2026-12-28")
                        .param("dateTo", "2026-12-30"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(0))
                .andExpect(jsonPath("$.totals.byCurrency.length()").value(0));
        mockMvc.perform(get(BASE + "/revenue", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("dateFrom", "2026-12-28"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE + "/revenue", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("dateFrom", "2026-12-30")
                        .param("dateTo", "2026-12-28"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE + "/revenue", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("dateFrom", "2025-12-28")
                        .param("dateTo", "2026-12-30"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE + "/revenue", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("groupBy", "campaign"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE + "/revenue", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("currency", "US"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE + "/revenue", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("status", "BOGUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void shouldComputeRunRateForecastInDisplayTimezoneMonth() throws Exception {
        Workspace workspace = createWorkspace("rev-forecast");
        UUID ws = workspace.getId();
        UserAccount owner = createActiveUser("rev-forecast-owner");
        createMembership(owner, workspace, "OWNER");
        Graph graph = seedGraph(workspace);
        insertFxRate("USD", "CNY", "7.1", LocalDate.parse("2026-12-01"));
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate yesterday = today.minusDays(1);
        insertMetric(ws, "ext-1", yesterday, 1000, 10, "10.00");
        insertMetric(ws, "ext-1", today, 1000, 10, "10.00");
        UUID conv1 = seedConversion(ws, graph, "fc-1", "APPROVED", "10.00", "USD", yesterday);
        seedCommission(ws, graph, conv1, graph.offerId(), graph.campaignId(), graph.networkAccountId(),
                "APPROVED", "10.00", "USD", yesterday);
        UUID conv2 = seedConversion(ws, graph, "fc-2", "APPROVED", "6.00", "USD", today);
        seedCommission(ws, graph, conv2, graph.offerId(), graph.campaignId(), graph.networkAccountId(),
                "APPROVED", "6.00", "USD", today);
        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"" + yesterday + "\",\"windowTo\":\"" + today + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));

        LocalDate monthStart = today.withDayOfMonth(1);
        LocalDate monthEnd = today.with(TemporalAdjusters.lastDayOfMonth());
        LocalDate avgStart = today.minusDays(6);
        BigDecimal monthToDate = BigDecimal.ZERO;
        BigDecimal avgSum = BigDecimal.ZERO;
        if (!yesterday.isBefore(monthStart)) {
            monthToDate = monthToDate.add(new BigDecimal("10.00"));
        }
        if (!today.isBefore(monthStart)) {
            monthToDate = monthToDate.add(new BigDecimal("6.00"));
        }
        if (!yesterday.isBefore(avgStart)) {
            avgSum = avgSum.add(new BigDecimal("10.00"));
        }
        if (!today.isBefore(avgStart)) {
            avgSum = avgSum.add(new BigDecimal("6.00"));
        }
        BigDecimal avg = avgSum.divide(BigDecimal.valueOf(7), 6, java.math.RoundingMode.HALF_UP);
        long remainingDays = java.time.temporal.ChronoUnit.DAYS.between(today, monthEnd);
        String expectedMonthToDate = monthToDate.setScale(6, java.math.RoundingMode.HALF_UP).toPlainString();
        String expectedProjected = monthToDate.add(avg.multiply(BigDecimal.valueOf(remainingDays)))
                .setScale(6, java.math.RoundingMode.HALF_UP).toPlainString();

        mockMvc.perform(get(BASE + "/revenue", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("dateFrom", yesterday.toString())
                        .param("dateTo", today.toString())
                        .param("forecast", "true"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.forecast.method").value("RUN_RATE"))
                .andExpect(jsonPath("$.forecast.currency").value("USD"))
                .andExpect(jsonPath("$.forecast.monthToDate").value(expectedMonthToDate))
                .andExpect(jsonPath("$.forecast.projectedMonthEnd").value(expectedProjected))
                .andExpect(jsonPath("$.forecast.asOfDate").value(today.toString()))
                .andExpect(jsonPath("$.forecast.monthStart").value(monthStart.toString()))
                .andExpect(jsonPath("$.forecast.monthEnd").value(monthEnd.toString()))
                .andExpect(jsonPath("$.forecast.disclaimer", containsString("不是净利润")))
                .andExpect(jsonPath("$.forecast.reason").doesNotExist());

        // second approved currency in the month: no cross-currency forecast without a currency filter
        UUID conv3 = seedConversion(ws, graph, "fc-3", "APPROVED", "2.00", "EUR", today);
        seedCommission(ws, graph, conv3, graph.offerId(), graph.campaignId(), graph.networkAccountId(),
                "APPROVED", "2.00", "EUR", today);
        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"" + today + "\",\"windowTo\":\"" + today + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
        mockMvc.perform(get(BASE + "/revenue", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("dateFrom", yesterday.toString())
                        .param("dateTo", today.toString())
                        .param("forecast", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.forecast.reason").value("MULTI_CURRENCY"))
                .andExpect(jsonPath("$.forecast.monthToDate").doesNotExist())
                .andExpect(jsonPath("$.forecast.projectedMonthEnd").doesNotExist());
        mockMvc.perform(get(BASE + "/revenue", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("dateFrom", yesterday.toString())
                        .param("dateTo", today.toString())
                        .param("forecast", "true")
                        .param("currency", "USD"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.forecast.currency").value("USD"))
                .andExpect(jsonPath("$.forecast.reason").doesNotExist());

        // no approved rows in the current month (fresh workspace): reason NO_APPROVED_DATA
        // (forecast always evaluates the display-timezone current month, not the requested window)
        Workspace emptyWorkspace = createWorkspace("rev-forecast-empty");
        UserAccount emptyOwner = createActiveUser("rev-forecast-empty-owner");
        createMembership(emptyOwner, emptyWorkspace, "OWNER");
        mockMvc.perform(get(BASE + "/revenue", emptyWorkspace.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(emptyOwner))
                        .param("forecast", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.forecast.reason").value("NO_APPROVED_DATA"))
                .andExpect(jsonPath("$.forecast.monthToDate").doesNotExist());
    }

    @Test
    void shouldReportRevenueSourceFreshnessFrom4_7Observations() throws Exception {
        Workspace workspace = createWorkspace("rev-fresh");
        UUID ws = workspace.getId();
        UserAccount owner = createActiveUser("rev-fresh-owner");
        createMembership(owner, workspace, "OWNER");
        Graph graph = seedGraph(workspace);
        insertFxRate("USD", "CNY", "7.1", LocalDate.parse("2026-12-01"));
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        insertMetric(ws, "ext-1", today, 1000, 10, "10.00");
        UUID conv = seedConversion(ws, graph, "fresh-1", "APPROVED", "10.00", "USD", today);
        seedCommission(ws, graph, conv, graph.offerId(), graph.campaignId(), graph.networkAccountId(),
                "APPROVED", "10.00", "USD", today);
        insertObservation(ws, graph, conv, today, Instant.now().minusSeconds(3 * 86_400L));
        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"" + today + "\",\"windowTo\":\"" + today + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));

        mockMvc.perform(get(BASE + "/data-freshness", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revenue.lastSuccessAt").exists())
                .andExpect(jsonPath("$.revenue.maxMetricDate").value(today.toString()))
                .andExpect(jsonPath("$.revenue.stale").value(true))
                .andExpect(jsonPath("$.overallStale").value(true));
    }

    private record Graph(
            UUID networkAccountId,
            UUID offerId,
            UUID offer2Id,
            UUID campaignId,
            UUID campaign2Id
    ) {
    }

    private Graph seedGraph(Workspace workspace) {
        UUID ws = workspace.getId();
        UUID networkAccountId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO network_accounts (id, workspace_id, network_id, label) "
                        + "VALUES (?, ?, (SELECT id FROM affiliate_networks WHERE code = 'bonusarrive'), ?)",
                networkAccountId, ws, "BonusArrive Account");
        UUID programId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO programs (id, workspace_id, network_account_id, name) VALUES (?, ?, ?, 'Patchology')",
                programId, ws, networkAccountId);
        UUID offer1 = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO offers (id, workspace_id, program_id, name, landing_url, tracking_url, currency) "
                        + "VALUES (?, ?, ?, 'Offer One', 'https://example.test/landing', 'https://example.test/track?ad=1', 'USD')",
                offer1, ws, programId);
        UUID offer2 = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO offers (id, workspace_id, program_id, name, landing_url, tracking_url, currency) "
                        + "VALUES (?, ?, ?, 'Offer Two', 'https://example.test/landing2', 'https://example.test/track?ad=2', 'USD')",
                offer2, ws, programId);
        UUID campaign1 = seedCampaign(ws, offer1, "Revenue Campaign One");
        UUID campaign2 = seedCampaign(ws, offer2, "Revenue Campaign Two");
        jdbcTemplate.update(
                "INSERT INTO traffic_source_accounts (workspace_id, traffic_source, external_account_id, name, currency, timezone) "
                        + "VALUES (?, 'GOOGLE_ADS', ?, 'Google Ads Main', 'CNY', 'Asia/Shanghai')",
                ws, CUSTOMER_ID);
        jdbcTemplate.update(
                "INSERT INTO campaign_ad_mappings (workspace_id, traffic_source, external_account_id, external_campaign_id, campaign_id, offer_id, country) "
                        + "VALUES (?, 'GOOGLE_ADS', ?, 'ext-1', ?, ?, 'US')",
                ws, CUSTOMER_ID, campaign1, offer1);
        jdbcTemplate.update(
                "INSERT INTO campaign_ad_mappings (workspace_id, traffic_source, external_account_id, external_campaign_id, campaign_id, offer_id, country) "
                        + "VALUES (?, 'GOOGLE_ADS', ?, 'ext-2', ?, ?, 'US')",
                ws, CUSTOMER_ID, campaign2, offer2);
        return new Graph(networkAccountId, offer1, offer2, campaign1, campaign2);
    }

    private UUID seedCampaign(UUID workspaceId, UUID offerId, String name) {
        UUID campaignId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO campaigns (id, workspace_id, traffic_source_id, offer_id, name, code, country) "
                        + "VALUES (?, ?, (SELECT id FROM traffic_sources WHERE code = 'GOOGLE_ADS'), ?, ?, ?, 'US')",
                campaignId, workspaceId, offerId, name,
                "c" + UUID.randomUUID().toString().replace("-", "").substring(0, 12));
        return campaignId;
    }

    private UUID seedConversion(
            UUID workspaceId,
            Graph graph,
            String externalId,
            String status,
            String commission,
            String currency,
            LocalDate localDate
    ) {
        UUID conversionId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO conversions (id, workspace_id, network_account_id, external_conversion_id, status, match_status, "
                        + "commission_amount, commission_currency, conversion_time, is_test, campaign_id, offer_id, "
                        + "campaign_local_date, external_account_id, external_campaign_id, external_adgroup_id) "
                        + "VALUES (?, ?, ?, ?, ?, 'MATCHED', ?, ?, ?, false, ?, ?, ?, ?, 'ext-1', '')",
                conversionId, workspaceId, graph.networkAccountId(), externalId, status,
                new BigDecimal(commission), currency,
                Timestamp.from(localDate.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(36000)),
                graph.campaignId(), graph.offerId(), localDate, CUSTOMER_ID);
        return conversionId;
    }

    private void seedCommission(
            UUID workspaceId,
            Graph graph,
            UUID conversionId,
            UUID offerId,
            UUID campaignId,
            UUID networkAccountId,
            String status,
            String amount,
            String currency,
            LocalDate metricDate
    ) {
        jdbcTemplate.update(
                "INSERT INTO commission_current_state (id, workspace_id, conversion_id, offer_id, campaign_id, "
                        + "network_account_id, status, amount, currency, metric_date, occurred_at, approved_at, reversed_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), workspaceId, conversionId, offerId, campaignId, networkAccountId,
                status, new BigDecimal(amount), currency, metricDate,
                Timestamp.from(metricDate.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(36000)),
                "APPROVED".equals(status)
                        ? Timestamp.from(metricDate.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(40000)) : null,
                "REVERSED".equals(status)
                        ? Timestamp.from(metricDate.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(50000)) : null);
    }

    private void insertObservation(
            UUID workspaceId,
            Graph graph,
            UUID conversionId,
            LocalDate metricDate,
            Instant recordedAt
    ) {
        jdbcTemplate.update(
                "INSERT INTO commission_platform_observations (workspace_id, conversion_id, offer_id, campaign_id, "
                        + "network_account_id, observed_status, raw_amount, raw_currency, raw_commission_amount, "
                        + "raw_commission_currency, conversion_time, campaign_local_date, metric_date, source_kind, "
                        + "observation_fingerprint, effective_at, recorded_at, observed_at) "
                        + "VALUES (?, ?, ?, ?, ?, 'APPROVED', 10.00, 'USD', 10.00, 'USD', ?, NULL, ?, 'MANUAL', ?, ?, ?, now())",
                workspaceId, conversionId, graph.offerId(), graph.campaignId(), graph.networkAccountId(),
                Timestamp.from(metricDate.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(36000)),
                metricDate, "a".repeat(64),
                Timestamp.from(recordedAt), Timestamp.from(recordedAt));
    }

    private void insertMetric(
            UUID workspaceId,
            String externalCampaignId,
            LocalDate day,
            long impressions,
            long clicks,
            String cost
    ) {
        jdbcTemplate.update(
                "INSERT INTO google_ads_daily_metrics (workspace_id, google_ads_customer_id, google_ads_campaign_id, "
                        + "report_date, impressions, clicks, cost, currency) VALUES (?, ?, ?, ?, ?, ?, ?, 'CNY')",
                workspaceId, CUSTOMER_ID, externalCampaignId, day, impressions, clicks, new BigDecimal(cost));
    }

    private void insertFxRate(String base, String quote, String rate, LocalDate effectiveFrom) {
        jdbcTemplate.update(
                "INSERT INTO fx_rates (base_currency, quote_currency, rate, effective_from, version, fetched_at, source) "
                        + "VALUES (?, ?, ?, ?, 1, now(), 'MANUAL') "
                        + "ON CONFLICT (base_currency, quote_currency, effective_from, version) DO NOTHING",
                base, quote, new BigDecimal(rate), effectiveFrom);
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

    private String str(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, String.class, args);
    }

    private int count(String sql, Object... args) {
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
                Path directory = Files.createTempDirectory("affiliateos-revenue-jwt-");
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
