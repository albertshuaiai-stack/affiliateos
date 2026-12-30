package com.affiliateos.backend.analytics.web;

import com.affiliateos.backend.analytics.application.AnalyticsRefreshInProgressException;
import com.affiliateos.backend.analytics.application.MetricCalculator;
import com.affiliateos.backend.analytics.application.MetricRefreshService;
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
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@AutoConfigureMockMvc
@Testcontainers
class AnalyticsControllerPostgresIntegrationTests {

    private static final String TEST_JWT_KEY_ID = "affiliateos-local-2026";
    private static final String BASE = "/api/v1/workspaces/{workspaceId}/analytics";
    private static final LocalDate DAY = LocalDate.parse("2026-12-29");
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

    @Autowired
    private MetricRefreshService metricRefreshService;

    @Test
    void shouldMaterializeSampleFactsRecomputeAndBeIdempotent() throws Exception {
        Workspace workspace = createWorkspace("analytics-sample");
        UUID ws = workspace.getId();
        UserAccount owner = createActiveUser("analytics-owner");
        createMembership(owner, workspace, "OWNER");
        Graph graph = seedGraph(workspace, "ext-1");
        insertFxRate("USD", "CNY", "7.1", LocalDate.parse("2026-12-01"));
        insertMetric(ws, CUSTOMER_ID, "ext-1", DAY, 5000, 230, "160.00", "CNY");
        insertConversion(ws, graph.networkAccountId(), "conv-approved", "APPROVED", "MATCHED",
                "9.60", "USD", Instant.parse("2026-12-29T10:00:00Z"), false,
                graph.campaignId(), graph.offerId(), DAY, CUSTOMER_ID);

        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"2026-12-29\",\"windowTo\":\"2026-12-29\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.refreshRunId").exists());

        UUID run1 = latestRun(ws);
        Map<String, Object> daily = jdbcTemplate.queryForMap(
                """
                SELECT impressions, clicks, cost_amount, conversions_approved, conversions_pending,
                       conversions_reversed, commission_approved, commission_reversed,
                       unmatched_conversions, unmatched_commission, fx_rate_avg, flags::text AS flags,
                       formula_version, refreshed_by_run_id
                FROM daily_metrics
                WHERE workspace_id = ? AND metric_date = ? AND currency = 'CNY'
                """, ws, DAY);
        assertEquals(5000L, ((Number) daily.get("impressions")).longValue());
        assertEquals(230L, ((Number) daily.get("clicks")).longValue());
        assertEquals(new BigDecimal("160.000000"), daily.get("cost_amount"));
        assertEquals(1, ((Number) daily.get("conversions_approved")).intValue());
        assertEquals(0, ((Number) daily.get("conversions_pending")).intValue());
        assertEquals(0, ((Number) daily.get("conversions_reversed")).intValue());
        assertEquals(new BigDecimal("68.160000"), daily.get("commission_approved"));
        assertEquals(new BigDecimal("0.000000"), daily.get("commission_reversed"));
        assertEquals(0, ((Number) daily.get("unmatched_conversions")).intValue());
        assertEquals(new BigDecimal("0.000000"), daily.get("unmatched_commission"));
        assertEquals(new BigDecimal("7.10000000"), daily.get("fx_rate_avg"));
        assertEquals("[]", daily.get("flags"));
        assertEquals("v2", daily.get("formula_version"));
        assertEquals(run1, daily.get("refreshed_by_run_id"));

        MetricCalculator.Kpis kpis = MetricCalculator.compute(
                5000, 230, (BigDecimal) daily.get("cost_amount"), 1, (BigDecimal) daily.get("commission_approved"));
        assertEquals(new BigDecimal("0.046000"), kpis.ctr());
        assertEquals(new BigDecimal("0.004348"), kpis.cvr());
        assertEquals(new BigDecimal("160.000000"), kpis.cpa());
        assertEquals(new BigDecimal("0.296348"), kpis.epc());
        assertEquals(new BigDecimal("0.426000"), kpis.roas());
        assertEquals(new BigDecimal("-0.574000"), kpis.roi());
        assertEquals(new BigDecimal("-91.840000"), kpis.contributionMargin());

        Map<String, Object> campaign = jdbcTemplate.queryForMap(
                """
                SELECT campaign_id, offer_id, channel, campaign_name, offer_name, content_asset_id,
                       impressions, clicks, cost_amount, conversions_approved, commission_approved,
                       fx_rate_avg, flags::text AS flags
                FROM campaign_metrics
                WHERE workspace_id = ? AND metric_date = ?
                """, ws, DAY);
        assertEquals(graph.campaignId(), campaign.get("campaign_id"));
        assertEquals(graph.offerId(), campaign.get("offer_id"));
        assertEquals("GOOGLE_ADS", campaign.get("channel"));
        assertEquals("Integration Campaign", campaign.get("campaign_name"));
        assertEquals("Patchology Offer", campaign.get("offer_name"));
        assertNull(campaign.get("content_asset_id"));
        assertEquals(5000L, ((Number) campaign.get("impressions")).longValue());
        assertEquals(new BigDecimal("160.000000"), campaign.get("cost_amount"));
        assertEquals(1, ((Number) campaign.get("conversions_approved")).intValue());
        assertEquals(new BigDecimal("68.160000"), campaign.get("commission_approved"));
        assertEquals(new BigDecimal("7.10000000"), campaign.get("fx_rate_avg"));
        assertEquals("[]", campaign.get("flags"));

        Map<String, Object> run = jdbcTemplate.queryForMap(
                """
                SELECT status, days_total, days_succeeded, days_failed, rows_written,
                       formula_version, trigger_type, source_scope, requested_by, started_at, finished_at
                FROM metric_refresh_runs WHERE id = ?
                """, run1);
        assertEquals("SUCCEEDED", run.get("status"));
        assertEquals(1, ((Number) run.get("days_total")).intValue());
        assertEquals(1, ((Number) run.get("days_succeeded")).intValue());
        assertEquals(0, ((Number) run.get("days_failed")).intValue());
        assertEquals(2L, ((Number) run.get("rows_written")).longValue());
        assertEquals("v2", run.get("formula_version"));
        assertEquals("MANUAL", run.get("trigger_type"));
        assertEquals("ALL", run.get("source_scope"));
        assertEquals(owner.getId(), run.get("requested_by"));
        assertNotNull(run.get("started_at"));
        assertNotNull(run.get("finished_at"));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'ANALYTICS_REFRESH_REQUESTED' "
                        + "AND resource_type = 'ANALYTICS_REFRESH_RUN' AND resource_id = ? AND actor_user_id = ?",
                ws, run1.toString(), owner.getId()));

        // recompute the same window: idempotent (same row count, new run id recorded)
        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"2026-12-29\",\"windowTo\":\"2026-12-29\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
        UUID run2 = latestRun(ws);
        assertFalse(run1.equals(run2));
        assertEquals(1, count("SELECT COUNT(*) FROM daily_metrics WHERE workspace_id = ?", ws));
        assertEquals(1, count("SELECT COUNT(*) FROM campaign_metrics WHERE workspace_id = ?", ws));
        assertEquals(run2, jdbcTemplate.queryForObject(
                "SELECT refreshed_by_run_id FROM daily_metrics WHERE workspace_id = ?", UUID.class, ws));

        // status change PENDING -> APPROVED -> REVERSED recompute replaces the row values
        jdbcTemplate.update(
                "UPDATE conversions SET status = 'REVERSED' WHERE workspace_id = ? AND external_conversion_id = 'conv-approved'",
                ws);
        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"2026-12-29\",\"windowTo\":\"2026-12-29\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
        Map<String, Object> reversed = jdbcTemplate.queryForMap(
                "SELECT conversions_approved, conversions_reversed, commission_approved, commission_reversed "
                        + "FROM daily_metrics WHERE workspace_id = ? AND metric_date = ? AND currency = 'CNY'",
                ws, DAY);
        assertEquals(0, ((Number) reversed.get("conversions_approved")).intValue());
        assertEquals(1, ((Number) reversed.get("conversions_reversed")).intValue());
        assertEquals(new BigDecimal("0.000000"), reversed.get("commission_approved"));
        assertEquals(new BigDecimal("68.160000"), reversed.get("commission_reversed"));
        assertEquals(1, count("SELECT COUNT(*) FROM daily_metrics WHERE workspace_id = ?", ws));
        assertEquals(1, count("SELECT COUNT(*) FROM campaign_metrics WHERE workspace_id = ?", ws));
        MetricCalculator.Kpis afterReverse = MetricCalculator.compute(
                5000, 230, new BigDecimal("160.000000"), 0, BigDecimal.ZERO);
        assertEquals(new BigDecimal("0.000000"), afterReverse.roas());
        assertNull(afterReverse.cpa());
        assertEquals(new BigDecimal("0.000000"), afterReverse.cvr());
        assertEquals(new BigDecimal("-1.000000"), afterReverse.roi());

        // Idempotency-Key: repeated request returns the same run, no new run/audit
        String idemBody = "{\"windowFrom\":\"2026-12-29\",\"windowTo\":\"2026-12-29\"}";
        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .header("Idempotency-Key", "idem-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(idemBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
        UUID idemRunId = latestRun(ws);
        int runsAfterIdem = count("SELECT COUNT(*) FROM metric_refresh_runs WHERE workspace_id = ?", ws);
        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .header("Idempotency-Key", "idem-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(idemBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refreshRunId").value(idemRunId.toString()));
        assertEquals(runsAfterIdem, count("SELECT COUNT(*) FROM metric_refresh_runs WHERE workspace_id = ?", ws));
        assertEquals(runsAfterIdem, count(
                "SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'ANALYTICS_REFRESH_REQUESTED'",
                ws));
    }

    @Test
    void shouldEnforcePermissionsValidationErrorsAndRunQueries() throws Exception {
        Workspace workspace = createWorkspace("analytics-perms");
        UUID ws = workspace.getId();
        UserAccount owner = createActiveUser("perms-owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount member = createActiveUser("perms-member");
        createMembership(member, workspace, "MEMBER");
        Workspace other = createWorkspace("analytics-other");
        UserAccount otherOwner = createActiveUser("other-owner");
        createMembership(otherOwner, other, "OWNER");

        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"2026-12-29\",\"windowTo\":\"2026-12-29\"}"))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(get(BASE + "/data-freshness", ws))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mockMvc.perform(get(BASE + "/refresh-runs", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(BASE + "/data-freshness", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(BASE + "/settings", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden());
        mockMvc.perform(put(BASE + "/settings", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"weekStart\":2}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"2026-12-30\",\"windowTo\":\"2026-12-29\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"2025-01-01\",\"windowTo\":\"2026-12-29\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"2026-12-29\",\"windowTo\":\"2026-12-29\",\"sourceScope\":\"COST\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"2026-12-29\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        // valid refresh for owner, then 409 on a second request while one is active
        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"2026-12-29\",\"windowTo\":\"2026-12-29\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
        UUID runId = latestRun(ws);

        UUID activeRunId = jdbcTemplate.queryForObject(
                "INSERT INTO metric_refresh_runs (workspace_id, trigger_type, source_scope, window_from, window_to, status, formula_version) "
                        + "VALUES (?, 'MANUAL', 'ALL', DATE '2026-12-29', DATE '2026-12-29', 'QUEUED', 'v2') RETURNING id",
                UUID.class, ws);
        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"2026-12-29\",\"windowTo\":\"2026-12-29\"}"))
                .andExpect(status().isConflict())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("ANALYTICS_REFRESH_IN_PROGRESS"));
        jdbcTemplate.update("DELETE FROM metric_refresh_runs WHERE id = ?", activeRunId);

        mockMvc.perform(get(BASE + "/refresh-runs", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("status", "SUCCEEDED")
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].refreshRunId").value(runId.toString()))
                .andExpect(jsonPath("$.content[0].status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(get(BASE + "/refresh-runs/" + runId, ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refreshRunId").value(runId.toString()));
        mockMvc.perform(get(BASE + "/refresh-runs/" + UUID.randomUUID(), ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ANALYTICS_REFRESH_NOT_FOUND"));
        mockMvc.perform(get(BASE + "/refresh-runs/" + runId, other.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(otherOwner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ANALYTICS_REFRESH_NOT_FOUND"));
        mockMvc.perform(get(BASE + "/refresh-runs", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("status", "BOGUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE + "/refresh-runs", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE + "/refresh-runs", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void shouldHandleMissingFxUnmatchedAndMissingMapping() throws Exception {
        Workspace workspace = createWorkspace("analytics-flags");
        UUID ws = workspace.getId();
        UserAccount owner = createActiveUser("flags-owner");
        createMembership(owner, workspace, "OWNER");
        Graph graph = seedGraph(workspace, "ext-mapped");
        insertMetric(ws, CUSTOMER_ID, "ext-unmapped", DAY, 1000, 50, "100.00", "CNY");
        // fx_rates is a global table shared by tests in this container: use EUR (no
        // EUR->CNY rate exists yet) so the missing-FX case is deterministic.
        insertConversion(ws, graph.networkAccountId(), "conv-fx", "APPROVED", "MATCHED",
                "5.00", "EUR", Instant.parse("2026-12-29T11:00:00Z"), false,
                graph.campaignId(), graph.offerId(), DAY, CUSTOMER_ID);
        insertConversion(ws, graph.networkAccountId(), "conv-unmatched", "PENDING", "UNMATCHED",
                "3.00", "EUR", Instant.parse("2026-12-29T12:00:00Z"), false,
                null, null, null, CUSTOMER_ID);

        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"2026-12-29\",\"windowTo\":\"2026-12-29\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));

        Map<String, Object> daily = jdbcTemplate.queryForMap(
                """
                SELECT cost_amount, conversions_approved, commission_approved, unmatched_conversions,
                       unmatched_commission, fx_rate_avg, flags::text AS flags
                FROM daily_metrics
                WHERE workspace_id = ? AND metric_date = ? AND currency = 'CNY'
                """, ws, DAY);
        assertEquals(new BigDecimal("100.000000"), daily.get("cost_amount"));
        assertEquals(1, ((Number) daily.get("conversions_approved")).intValue());
        assertEquals(new BigDecimal("0.000000"), daily.get("commission_approved"));
        assertEquals(1, ((Number) daily.get("unmatched_conversions")).intValue());
        assertEquals(new BigDecimal("3.000000"), daily.get("unmatched_commission"));
        assertNull(daily.get("fx_rate_avg"));
        String dailyFlags = (String) daily.get("flags");
        assertTrue(dailyFlags.contains("MISSING_FX"), dailyFlags);
        assertTrue(dailyFlags.contains("UNMATCHED_EXCLUDED"), dailyFlags);

        List<Map<String, Object>> campaigns = jdbcTemplate.queryForList(
                """
                SELECT campaign_id, cost_amount, conversions_approved, commission_approved, flags::text AS flags
                FROM campaign_metrics
                WHERE workspace_id = ? AND metric_date = ?
                """, ws, DAY);
        assertEquals(2, campaigns.size());
        Map<String, Object> unmapped = campaigns.stream()
                .filter(row -> row.get("campaign_id") == null).findFirst().orElseThrow();
        assertEquals(new BigDecimal("100.000000"), unmapped.get("cost_amount"));
        assertTrue(((String) unmapped.get("flags")).contains("MISSING_MAPPING"));
        Map<String, Object> mapped = campaigns.stream()
                .filter(row -> row.get("campaign_id") != null).findFirst().orElseThrow();
        assertEquals(1, ((Number) mapped.get("conversions_approved")).intValue());
        assertEquals(new BigDecimal("0.000000"), mapped.get("commission_approved"));
        assertTrue(((String) mapped.get("flags")).contains("MISSING_FX"));
        assertTrue(((String) mapped.get("flags")).contains("MISSING_METRICS"));
        // unmatched conversions never create a campaign bucket
        assertEquals(0, count(
                "SELECT COUNT(*) FROM campaign_metrics WHERE workspace_id = ? AND campaign_id IS NULL AND conversions_approved > 0",
                ws));

        // FX arrives: the next recompute normalizes the approved commission (5.00 * 7.1 = 35.50)
        insertFxRate("EUR", "CNY", "7.1", LocalDate.parse("2026-12-01"));
        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"2026-12-29\",\"windowTo\":\"2026-12-29\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
        Map<String, Object> dailyAfter = jdbcTemplate.queryForMap(
                """
                SELECT commission_approved, fx_rate_avg, flags::text AS flags
                FROM daily_metrics
                WHERE workspace_id = ? AND metric_date = ? AND currency = 'CNY'
                """, ws, DAY);
        assertEquals(new BigDecimal("35.500000"), dailyAfter.get("commission_approved"));
        assertEquals(new BigDecimal("7.10000000"), dailyAfter.get("fx_rate_avg"));
        assertFalse(((String) dailyAfter.get("flags")).contains("MISSING_FX"));
        assertTrue(((String) dailyAfter.get("flags")).contains("UNMATCHED_EXCLUDED"));
        assertEquals(1, count("SELECT COUNT(*) FROM daily_metrics WHERE workspace_id = ?", ws));
    }

    @Test
    void shouldReadFreshnessAndManageSettings() throws Exception {
        Workspace workspace = createWorkspace("analytics-fresh");
        UUID ws = workspace.getId();
        UserAccount owner = createActiveUser("fresh-owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount member = createActiveUser("fresh-member");
        createMembership(member, workspace, "MEMBER");
        Graph graph = seedGraph(workspace, "ext-fresh");
        insertMetric(ws, CUSTOMER_ID, "ext-fresh", DAY, 5000, 230, "160.00", "CNY");
        insertConversion(ws, graph.networkAccountId(), "conv-fresh", "APPROVED", "MATCHED",
                "9.60", "USD", Instant.parse("2026-12-29T10:00:00Z"), false,
                graph.campaignId(), graph.offerId(), DAY, CUSTOMER_ID);

        mockMvc.perform(get(BASE + "/data-freshness", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.cost.maxMetricDate").value("2026-12-29"))
                .andExpect(jsonPath("$.cost.stale").value(false))
                .andExpect(jsonPath("$.conversion.maxMetricDate").value("2026-12-29"))
                .andExpect(jsonPath("$.conversion.stale").value(false))
                .andExpect(jsonPath("$.revenue.stale").value(false))
                .andExpect(jsonPath("$.overallStale").value(false))
                .andExpect(jsonPath("$.lastRefreshRunId").doesNotExist());

        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"2026-12-29\",\"windowTo\":\"2026-12-29\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
        UUID runId = latestRun(ws);
        mockMvc.perform(get(BASE + "/data-freshness", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lastRefreshRunId").value(runId.toString()))
                .andExpect(jsonPath("$.cost.lagSeconds").isNumber())
                .andExpect(jsonPath("$.cost.lastSuccessAt").exists())
                .andExpect(jsonPath("$.cost.stale").value(false));
        mockMvc.perform(get(BASE + "/data-freshness", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden());

        mockMvc.perform(get(BASE + "/settings", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.displayTimezone").value("UTC"))
                .andExpect(jsonPath("$.weekStart").value(1));
        mockMvc.perform(put(BASE + "/settings", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayTimezone\":\"Asia/Shanghai\",\"weekStart\":7}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayTimezone").value("Asia/Shanghai"))
                .andExpect(jsonPath("$.weekStart").value(7));
        mockMvc.perform(get(BASE + "/settings", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayTimezone").value("Asia/Shanghai"))
                .andExpect(jsonPath("$.weekStart").value(7));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'ANALYTICS_SETTINGS_UPDATED' "
                        + "AND resource_type = 'ANALYTICS_SETTINGS'", ws));
        mockMvc.perform(put(BASE + "/settings", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayTimezone\":\"Not/AZone\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(put(BASE + "/settings", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"weekStart\":8}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(put(BASE + "/settings", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void shouldKeepEachConversionInExactlyOneCurrencyBucket() throws Exception {
        Workspace workspace = createWorkspace("analytics-multicurrency");
        UUID ws = workspace.getId();
        UserAccount owner = createActiveUser("multi-owner");
        createMembership(owner, workspace, "OWNER");
        Graph cny = seedGraphFor(workspace, CUSTOMER_ID, "CNY", "Asia/Shanghai", "ext-cny");
        Graph usd = seedGraphFor(workspace, "4444555566", "USD", "America/New_York", "ext-usd");
        insertFxRate("USD", "CNY", "7.1", LocalDate.parse("2026-12-01"));
        insertMetric(ws, CUSTOMER_ID, "ext-cny", DAY, 1000, 10, "100.00", "CNY");
        insertMetric(ws, "4444555566", "ext-usd", DAY, 500, 5, "50.00", "USD");
        insertConversion(ws, cny.networkAccountId(), "conv-cny", "APPROVED", "MATCHED",
                "5.00", "USD", Instant.parse("2026-12-29T10:00:00Z"), false,
                cny.campaignId(), cny.offerId(), DAY, CUSTOMER_ID);
        insertConversion(ws, usd.networkAccountId(), "conv-usd", "APPROVED", "MATCHED",
                "7.00", "USD", Instant.parse("2026-12-29T11:00:00Z"), false,
                usd.campaignId(), usd.offerId(), DAY, "4444555566");
        insertConversion(ws, usd.networkAccountId(), "conv-unmatched-usd", "PENDING", "UNMATCHED",
                "3.00", "USD", Instant.parse("2026-12-29T12:00:00Z"), false,
                null, null, null, "4444555566");

        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"2026-12-29\",\"windowTo\":\"2026-12-29\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));

        List<Map<String, Object>> daily = jdbcTemplate.queryForList(
                "SELECT currency, cost_amount, conversions_approved, commission_approved, unmatched_conversions, unmatched_commission "
                        + "FROM daily_metrics WHERE workspace_id = ? AND metric_date = ? ORDER BY currency", ws, DAY);
        assertEquals(2, daily.size());
        Map<String, Object> cnyRow = daily.get(0);
        Map<String, Object> usdRow = daily.get(1);
        assertEquals("CNY", cnyRow.get("currency"));
        assertEquals("USD", usdRow.get("currency"));
        assertEquals(new BigDecimal("100.000000"), cnyRow.get("cost_amount"));
        assertEquals(1, ((Number) cnyRow.get("conversions_approved")).intValue());
        assertEquals(new BigDecimal("35.500000"), cnyRow.get("commission_approved"));
        assertEquals(0, ((Number) cnyRow.get("unmatched_conversions")).intValue());
        assertEquals(new BigDecimal("50.000000"), usdRow.get("cost_amount"));
        assertEquals(1, ((Number) usdRow.get("conversions_approved")).intValue());
        assertEquals(new BigDecimal("7.000000"), usdRow.get("commission_approved"));
        assertEquals(1, ((Number) usdRow.get("unmatched_conversions")).intValue());
        assertEquals(new BigDecimal("3.000000"), usdRow.get("unmatched_commission"));
        // every conversion is counted exactly once across currency buckets (review P2-2)
        assertEquals(2, count(
                "SELECT COALESCE(SUM(conversions_approved), 0) FROM daily_metrics WHERE workspace_id = ? AND metric_date = ?",
                ws, DAY));
        assertEquals(1, count(
                "SELECT COALESCE(SUM(unmatched_conversions), 0) FROM daily_metrics WHERE workspace_id = ? AND metric_date = ?",
                ws, DAY));
        assertEquals(2, count(
                "SELECT COALESCE(SUM(conversions_approved), 0) FROM campaign_metrics WHERE workspace_id = ? AND metric_date = ?",
                ws, DAY));
        assertEquals(2, count("SELECT COUNT(*) FROM campaign_metrics WHERE workspace_id = ? AND metric_date = ?", ws, DAY));
        assertEquals(2, count(
                "SELECT COALESCE(SUM(conversions_approved), 0) FROM campaign_metrics WHERE workspace_id = ? AND metric_date = ?",
                ws, DAY));
    }

    @Test
    void shouldRecomputeOnlyRequestedWindowAndRemoveVanishedDimensions() throws Exception {
        Workspace workspace = createWorkspace("analytics-window");
        UUID ws = workspace.getId();
        UserAccount owner = createActiveUser("window-owner");
        createMembership(owner, workspace, "OWNER");
        Graph graph = seedGraph(workspace, "ext-win");
        LocalDate day1 = LocalDate.parse("2026-12-27");
        LocalDate day2 = LocalDate.parse("2026-12-28");
        insertMetric(ws, CUSTOMER_ID, "ext-win", day1, 100, 10, "10.00", "CNY");
        insertMetric(ws, CUSTOMER_ID, "ext-win", day2, 200, 20, "20.00", "CNY");

        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"2026-12-27\",\"windowTo\":\"2026-12-28\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
        assertEquals(2, count("SELECT COUNT(*) FROM daily_metrics WHERE workspace_id = ?", ws));
        assertEquals(2, count("SELECT COUNT(*) FROM campaign_metrics WHERE workspace_id = ?", ws));
        // both days are mapped to the same campaign: two mapped campaign rows
        assertEquals(2, count(
                "SELECT COUNT(*) FROM campaign_metrics WHERE workspace_id = ? AND campaign_id = ?",
                ws, graph.campaignId()));
        UUID firstRun = jdbcTemplate.queryForObject(
                "SELECT refreshed_by_run_id FROM daily_metrics WHERE workspace_id = ? AND metric_date = ?",
                UUID.class, ws, day1);

        // mapping archived: recomputing day2 must remove the vanished mapped dimension row
        jdbcTemplate.update(
                "UPDATE campaign_ad_mappings SET mapping_status = 'ARCHIVED' WHERE workspace_id = ? AND external_campaign_id = 'ext-win'",
                ws);
        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"2026-12-28\",\"windowTo\":\"2026-12-28\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM campaign_metrics WHERE workspace_id = ? AND metric_date = ?", ws, day2));
        assertEquals(0, count(
                "SELECT COUNT(*) FROM campaign_metrics WHERE workspace_id = ? AND metric_date = ? AND campaign_id = ?",
                ws, day2, graph.campaignId()));
        Map<String, Object> day2Campaign = jdbcTemplate.queryForMap(
                "SELECT campaign_id, flags::text AS flags FROM campaign_metrics WHERE workspace_id = ? AND metric_date = ?",
                ws, day2);
        assertNull(day2Campaign.get("campaign_id"));
        assertTrue(((String) day2Campaign.get("flags")).contains("MISSING_MAPPING"));
        // day1 was not in the requested window: untouched (same run id, same mapped row)
        assertEquals(firstRun, jdbcTemplate.queryForObject(
                "SELECT refreshed_by_run_id FROM daily_metrics WHERE workspace_id = ? AND metric_date = ?",
                UUID.class, ws, day1));
        assertEquals(graph.campaignId(), jdbcTemplate.queryForObject(
                "SELECT campaign_id FROM campaign_metrics WHERE workspace_id = ? AND metric_date = ?",
                UUID.class, ws, day1));
        // day1 + day2 daily rows (the window delete never dropped the untouched day)
        assertEquals(2, count("SELECT COUNT(*) FROM daily_metrics WHERE workspace_id = ?", ws));
        assertEquals(1, count("SELECT COUNT(*) FROM daily_metrics WHERE workspace_id = ? AND metric_date = ?", ws, day2));

        // workspace scope of the window delete: another workspace's same-day rows stay intact
        Workspace other = createWorkspace("analytics-window-other");
        UserAccount otherOwner = createActiveUser("window-other-owner");
        createMembership(otherOwner, other, "OWNER");
        insertMetric(other.getId(), CUSTOMER_ID, "ext-win", day2, 300, 30, "30.00", "CNY");
        mockMvc.perform(post(BASE + "/refresh", other.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(otherOwner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"2026-12-28\",\"windowTo\":\"2026-12-28\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
        UUID otherRun = jdbcTemplate.queryForObject(
                "SELECT refreshed_by_run_id FROM daily_metrics WHERE workspace_id = ? AND metric_date = ?",
                UUID.class, other.getId(), day2);
        // recompute ws day2 again: the other workspace's row keeps its run id (DELETE is workspace+day scoped)
        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"2026-12-28\",\"windowTo\":\"2026-12-28\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
        assertEquals(otherRun, jdbcTemplate.queryForObject(
                "SELECT refreshed_by_run_id FROM daily_metrics WHERE workspace_id = ? AND metric_date = ?",
                UUID.class, other.getId(), day2));
        assertEquals(1, count("SELECT COUNT(*) FROM daily_metrics WHERE workspace_id = ?", other.getId()));
    }

    @Test
    void shouldAllowOnlyOneConcurrentRefreshRequest() throws Exception {
        Workspace workspace = createWorkspace("analytics-concurrent");
        UUID ws = workspace.getId();
        UserAccount owner = createActiveUser("concurrent-owner");
        createMembership(owner, workspace, "OWNER");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();
        List<Throwable> unexpected = Collections.synchronizedList(new ArrayList<>());
        for (int i = 0; i < 2; i++) {
            pool.submit(() -> {
                try {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    metricRefreshService.requestRefresh(owner.getId(), ws, DAY, DAY, null, null);
                    successes.incrementAndGet();
                } catch (AnalyticsRefreshInProgressException exception) {
                    conflicts.incrementAndGet();
                } catch (Throwable throwable) {
                    unexpected.add(throwable);
                }
            });
        }
        assertTrue(ready.await(10, TimeUnit.SECONDS));
        start.countDown();
        pool.shutdown();
        assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS));
        assertTrue(unexpected.isEmpty(), unexpected.toString());
        assertEquals(1, successes.get());
        assertEquals(1, conflicts.get());
        assertEquals(1, count("SELECT COUNT(*) FROM metric_refresh_runs WHERE workspace_id = ?", ws));
    }

    private record Graph(UUID networkAccountId, UUID offerId, UUID campaignId) {
    }

    private Graph seedGraph(Workspace workspace, String externalCampaignId) {
        return seedGraphFor(workspace, CUSTOMER_ID, "CNY", "Asia/Shanghai", externalCampaignId);
    }

    private Graph seedGraphFor(
            Workspace workspace,
            String customerId,
            String currency,
            String timezone,
            String externalCampaignId
    ) {
        UUID ws = workspace.getId();
        UUID networkAccountId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO network_accounts (id, workspace_id, network_id, label) "
                        + "VALUES (?, ?, (SELECT id FROM affiliate_networks WHERE code = 'bonusarrive'), ?)",
                networkAccountId, ws, "BonusArrive " + customerId);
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
                        + "VALUES (?, ?, (SELECT id FROM traffic_sources WHERE code = 'GOOGLE_ADS'), ?, 'Integration Campaign', ?, 'US')",
                campaignId, ws, offerId, "c" + UUID.randomUUID().toString().replace("-", "").substring(0, 12));
        jdbcTemplate.update(
                "INSERT INTO traffic_source_accounts (workspace_id, traffic_source, external_account_id, name, currency, timezone) "
                        + "VALUES (?, 'GOOGLE_ADS', ?, ?, ?, ?)",
                ws, customerId, "Google Ads " + customerId, currency, timezone);
        jdbcTemplate.update(
                "INSERT INTO campaign_ad_mappings (workspace_id, traffic_source, external_account_id, external_campaign_id, campaign_id, offer_id, country) "
                        + "VALUES (?, 'GOOGLE_ADS', ?, ?, ?, ?, 'US')",
                ws, customerId, externalCampaignId, campaignId, offerId);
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
        // fx_rates is global (not workspace-scoped) and shared by all tests in this
        // container: keep the insert idempotent (same rate/effective/version).
        jdbcTemplate.update(
                "INSERT INTO fx_rates (base_currency, quote_currency, rate, effective_from, version, fetched_at, source) "
                        + "VALUES (?, ?, ?, ?, 1, now(), 'MANUAL') "
                        + "ON CONFLICT (base_currency, quote_currency, effective_from, version) DO NOTHING",
                base, quote, new BigDecimal(rate), effectiveFrom);
    }

    private UUID latestRun(UUID workspaceId) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM metric_refresh_runs WHERE workspace_id = ? ORDER BY created_at DESC, id DESC LIMIT 1",
                UUID.class, workspaceId);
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
                Path directory = Files.createTempDirectory("affiliateos-analytics-http-jwt-");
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
