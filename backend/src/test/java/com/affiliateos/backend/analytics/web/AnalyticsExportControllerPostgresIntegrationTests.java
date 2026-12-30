package com.affiliateos.backend.analytics.web;

import com.affiliateos.backend.analytics.application.AnalyticsExportWorker;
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
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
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

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "management.health.redis.enabled=false",
        "affiliateos.analytics.export.worker-enabled=false",
        "affiliateos.analytics.export.daily-quota=3"
})
@AutoConfigureMockMvc
@Testcontainers
class AnalyticsExportControllerPostgresIntegrationTests {

    private static final String TEST_JWT_KEY_ID = "affiliateos-local-2026";
    private static final String BASE = "/api/v1/workspaces/{workspaceId}/analytics";
    private static final String CUSTOMER_ID = "8562996950";
    private static final LocalDate DAY = LocalDate.parse("2026-12-29");
    private static final String EXPORT_BODY =
            "{\"reportType\":\"OVERVIEW_TREND\",\"params\":{\"dateFrom\":\"2026-12-29\",\"dateTo\":\"2026-12-29\"}}";
    private static final String CAMPAIGN_EXPORT_BODY =
            "{\"reportType\":\"CAMPAIGN_PERFORMANCE\",\"params\":{\"dateFrom\":\"2026-12-29\",\"dateTo\":\"2026-12-29\"}}";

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
    private AnalyticsExportWorker exportWorker;

    @Test
    void shouldExportOverviewAndCampaignPerformanceCsvWithDisclosure() throws Exception {
        Workspace workspace = createWorkspace("export-main");
        UUID ws = workspace.getId();
        UserAccount owner = createActiveUser("export-owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount member = createActiveUser("export-member");
        createMembership(member, workspace, "MEMBER");
        Workspace other = createWorkspace("export-other");
        UserAccount otherOwner = createActiveUser("export-other-owner");
        createMembership(otherOwner, other, "OWNER");

        Graph graph = seedGraph(workspace, "ext-1", "Patch, \"Comma\" Campaign");
        seedExtraCampaign(ws, graph.offerId(), CUSTOMER_ID, "ext-2", "=HYPERLINK(\"http://evil\",\"x\")");
        insertFxRate("USD", "CNY", "7.1", LocalDate.parse("2026-12-01"));
        insertMetric(ws, CUSTOMER_ID, "ext-1", DAY, 5000, 230, "160.00", "CNY");
        insertMetric(ws, CUSTOMER_ID, "ext-2", DAY, 100, 10, "10.00", "CNY");
        insertConversion(ws, graph.networkAccountId(), "conv-approved", "APPROVED", "MATCHED",
                "9.60", "USD", Instant.parse("2026-12-29T10:00:00Z"), false,
                graph.campaignId(), graph.offerId(), DAY, CUSTOMER_ID);

        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"2026-12-29\",\"windowTo\":\"2026-12-29\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));

        // ---- create OVERVIEW_TREND export: 202 QUEUED ----
        mockMvc.perform(post(BASE + "/exports", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(EXPORT_BODY))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.exportId").exists())
                .andExpect(jsonPath("$.status").value("QUEUED"));
        UUID overviewJob = latestJob(ws);
        assertEquals(1, count(
                "SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'ANALYTICS_EXPORT_REQUESTED' "
                        + "AND resource_type = 'ANALYTICS_EXPORT' AND resource_id = ?", ws, overviewJob.toString()));

        mockMvc.perform(get(BASE + "/exports/" + overviewJob, ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("QUEUED"))
                .andExpect(jsonPath("$.fileRef").doesNotExist())
                .andExpect(jsonPath("$.fileStore").doesNotExist());
        mockMvc.perform(get(BASE + "/exports/" + overviewJob + "/download", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ANALYTICS_EXPORT_NOT_READY"));

        // ---- worker processes the queued job ----
        exportWorker.processPending();
        mockMvc.perform(get(BASE + "/exports/" + overviewJob, ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.rowCount").value(1))
                .andExpect(jsonPath("$.errorCode").doesNotExist());
        // not downloaded yet
        assertEquals(0, count("SELECT downloaded_count FROM export_jobs WHERE id = ?", overviewJob));

        // ---- download CSV: BOM, # disclosure header, R3-05 columns, no-store ----
        MvcResult download = mockMvc.perform(get(BASE + "/exports/" + overviewJob + "/download", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Content-Type", containsString("text/csv")))
                .andExpect(header().string("Content-Disposition",
                        containsString("attachment; filename=\"analytics-overview_trend-2026-12-29_2026-12-29.csv\"")))
                .andReturn();
        byte[] bytes = download.getResponse().getContentAsByteArray();
        assertEquals((byte) 0xEF, bytes[0]);
        assertEquals((byte) 0xBB, bytes[1]);
        assertEquals((byte) 0xBF, bytes[2]);
        String csv = new String(bytes, StandardCharsets.UTF_8);
        String[] lines = csv.split("\n");
        assertTrue(lines[0].startsWith("\uFEFF# 本报表为可归因贡献毛利（估算）/贡献利润，不是净利润"), lines[0]);
        assertTrue(lines[0].contains("未含其他成本"), lines[0]);
        assertTrue(lines[0].contains("公式 v2"), lines[0]);
        assertTrue(lines[0].contains("数据状态：PROVISIONAL"), lines[0]);
        assertFalse(lines[0].contains("Realized Profit"), lines[0]);
        assertFalse(lines[0].contains("Net profit"), lines[0]);
        assertTrue(lines[1].startsWith("# reportType=OVERVIEW_TREND; dateFrom=2026-12-29; dateTo=2026-12-29"));
        assertTrue(lines[2].contains("formula_version,data_state,flags"));
        assertTrue(csv.contains("2026-12-29,CNY,5100,240,170.000000,"));
        assertTrue(csv.contains("68.160000,"));
        assertTrue(csv.contains(",7.10000000,v2,PROVISIONAL,"));

        assertEquals(1, count("SELECT downloaded_count FROM export_jobs WHERE id = ?", overviewJob));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'ANALYTICS_EXPORT_DOWNLOADED' "
                        + "AND resource_id = ?", ws, overviewJob.toString()));

        // ---- CAMPAIGN_PERFORMANCE export: CSV quoting + formula injection neutralised ----
        mockMvc.perform(post(BASE + "/exports", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CAMPAIGN_EXPORT_BODY))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("QUEUED"));
        UUID campaignJob = latestJob(ws);
        exportWorker.processPending();
        MvcResult campaignDownload = mockMvc.perform(get(BASE + "/exports/" + campaignJob + "/download", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isOk())
                .andReturn();
        String campaignCsv = new String(campaignDownload.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        assertTrue(campaignCsv.contains("campaign_name"));
        assertTrue(campaignCsv.contains("Patch, \"\"Comma\"\""), campaignCsv);
        assertTrue(campaignCsv.contains("\"'=HYPERLINK(\"\"http://evil\"\",\"\"x\"\")\""), campaignCsv);
        assertEquals(2, count("SELECT row_count FROM export_jobs WHERE id = ?", campaignJob));

        // ---- idempotency: same Idempotency-Key returns the same job, no new row ----
        int beforeIdem = count("SELECT COUNT(*) FROM export_jobs WHERE workspace_id = ?", ws);
        mockMvc.perform(post(BASE + "/exports", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .header("Idempotency-Key", "idem-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(EXPORT_BODY))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("QUEUED"));
        UUID idemJob = latestJob(ws);
        assertEquals(beforeIdem + 1, count("SELECT COUNT(*) FROM export_jobs WHERE workspace_id = ?", ws));
        mockMvc.perform(post(BASE + "/exports", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .header("Idempotency-Key", "idem-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(EXPORT_BODY))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.exportId").value(idemJob.toString()));
        assertEquals(beforeIdem + 1, count("SELECT COUNT(*) FROM export_jobs WHERE workspace_id = ?", ws));
        // daily quota (3 new jobs per UTC day in this test context) reached -> 429
        mockMvc.perform(post(BASE + "/exports", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(EXPORT_BODY))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("ANALYTICS_EXPORT_QUOTA_EXCEEDED"));

        // ---- list / permissions / validation ----
        mockMvc.perform(get(BASE + "/exports", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("status", "SUCCEEDED")
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(get(BASE + "/exports", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("status", "BOGUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(BASE + "/exports/" + UUID.randomUUID(), ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ANALYTICS_EXPORT_NOT_FOUND"));
        mockMvc.perform(get(BASE + "/exports/" + overviewJob, other.getId())
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(otherOwner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ANALYTICS_EXPORT_NOT_FOUND"));

        mockMvc.perform(post(BASE + "/exports", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(EXPORT_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(get(BASE + "/exports", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(BASE + "/exports/" + overviewJob + "/download", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(BASE + "/exports", ws))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        mockMvc.perform(post(BASE + "/exports", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reportType\":\"REVENUE\",\"params\":{\"dateFrom\":\"2026-12-29\",\"dateTo\":\"2026-12-29\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(post(BASE + "/exports", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reportType\":\"BOGUS\",\"params\":{\"dateFrom\":\"2026-12-29\",\"dateTo\":\"2026-12-29\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(post(BASE + "/exports", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reportType\":\"OVERVIEW_TREND\",\"params\":{\"dateFrom\":\"2026-12-29\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(post(BASE + "/exports", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reportType\":\"OVERVIEW_TREND\",\"params\":{\"dateFrom\":\"2025-01-01\",\"dateTo\":\"2026-12-29\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(post(BASE + "/exports", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reportType\":\"OVERVIEW_TREND\",\"params\":{\"dateFrom\":\"2026-12-29\",\"dateTo\":\"2026-12-29\",\"groupBy\":\"campaign\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(post(BASE + "/exports", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reportType\":\"OVERVIEW_TREND\",\"params\":{\"dateFrom\":\"2026-12-29\",\"dateTo\":\"2026-12-29\",\"currency\":\"US\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void shouldReportFailedExpiredAndUnknownExports() throws Exception {
        Workspace workspace = createWorkspace("export-errors");
        UUID ws = workspace.getId();
        UserAccount owner = createActiveUser("export-errors-owner");
        createMembership(owner, workspace, "OWNER");
        seedGraph(workspace, "ext-err", "Error Campaign");
        insertMetric(ws, CUSTOMER_ID, "ext-err", DAY, 100, 10, "5.00", "CNY");
        mockMvc.perform(post(BASE + "/refresh", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"windowFrom\":\"2026-12-29\",\"windowTo\":\"2026-12-29\"}"))
                .andExpect(status().isOk());

        // failed job: download -> 409 ANALYTICS_EXPORT_FAILED
        UUID failedId = jdbcTemplate.queryForObject(
                "INSERT INTO export_jobs (workspace_id, requested_by, report_type, params, status, error_code, error_message) "
                        + "VALUES (?, ?, 'OVERVIEW_TREND', '{\"dateFrom\":\"2026-12-29\",\"dateTo\":\"2026-12-29\"}'::jsonb, 'FAILED', 'EXPORT_FAILED', 'boom') RETURNING id",
                UUID.class, ws, owner.getId());
        mockMvc.perform(get(BASE + "/exports/" + failedId + "/download", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ANALYTICS_EXPORT_FAILED"));

        // expired job: expires_at in the past -> download 409 ANALYTICS_EXPORT_EXPIRED and status EXPIRED
        UUID expiredId = jdbcTemplate.queryForObject(
                "INSERT INTO export_jobs (workspace_id, requested_by, report_type, params, status, file_store, file_ref, file_size_bytes, row_count, started_at, finished_at, expires_at) "
                        + "VALUES (?, ?, 'OVERVIEW_TREND', '{\"dateFrom\":\"2026-12-29\",\"dateTo\":\"2026-12-29\"}'::jsonb, 'SUCCEEDED', 'LOCAL', 'missing/file.csv', 10, 1, now() - interval '9 days', now() - interval '8 days', now() - interval '1 day') RETURNING id",
                UUID.class, ws, owner.getId());
        mockMvc.perform(get(BASE + "/exports/" + expiredId + "/download", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ANALYTICS_EXPORT_EXPIRED"));
        assertEquals("EXPIRED", jdbcTemplate.queryForObject(
                "SELECT status FROM export_jobs WHERE id = ?", String.class, expiredId));
        mockMvc.perform(get(BASE + "/exports/" + expiredId + "/download", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ANALYTICS_EXPORT_EXPIRED"));

        // worker cleanup marks overdue SUCCEEDED jobs EXPIRED
        UUID overdueId = jdbcTemplate.queryForObject(
                "INSERT INTO export_jobs (workspace_id, requested_by, report_type, params, status, file_store, file_ref, file_size_bytes, row_count, started_at, finished_at, expires_at) "
                        + "VALUES (?, ?, 'CAMPAIGN_PERFORMANCE', '{\"dateFrom\":\"2026-12-29\",\"dateTo\":\"2026-12-29\"}'::jsonb, 'SUCCEEDED', 'LOCAL', 'missing/overdue.csv', 10, 1, now() - interval '9 days', now() - interval '8 days', now() - interval '1 hour') RETURNING id",
                UUID.class, ws, owner.getId());
        exportWorker.expireOverdue();
        assertEquals("EXPIRED", jdbcTemplate.queryForObject(
                "SELECT status FROM export_jobs WHERE id = ?", String.class, overdueId));

        // a ready export whose file vanished -> 409 ANALYTICS_EXPORT_FAILED
        UUID missingFileId = jdbcTemplate.queryForObject(
                "INSERT INTO export_jobs (workspace_id, requested_by, report_type, params, status, file_store, file_ref, file_size_bytes, row_count, started_at, finished_at, expires_at) "
                        + "VALUES (?, ?, 'OVERVIEW_TREND', '{\"dateFrom\":\"2026-12-29\",\"dateTo\":\"2026-12-29\"}'::jsonb, 'SUCCEEDED', 'LOCAL', 'missing/gone.csv', 10, 1, now(), now(), now() + interval '7 days') RETURNING id",
                UUID.class, ws, owner.getId());
        mockMvc.perform(get(BASE + "/exports/" + missingFileId + "/download", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ANALYTICS_EXPORT_FAILED"));

        mockMvc.perform(get(BASE + "/exports/" + UUID.randomUUID(), ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ANALYTICS_EXPORT_NOT_FOUND"));
    }

    private record Graph(UUID networkAccountId, UUID offerId, UUID campaignId) {
    }

    private Graph seedGraph(Workspace workspace, String externalCampaignId, String campaignName) {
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
        UUID campaignId = seedExtraCampaign(ws, offerId, CUSTOMER_ID, externalCampaignId, campaignName);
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

    private UUID latestJob(UUID workspaceId) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM export_jobs WHERE workspace_id = ? ORDER BY created_at DESC, id DESC LIMIT 1",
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
                Path directory = Files.createTempDirectory("affiliateos-analytics-export-jwt-");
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
