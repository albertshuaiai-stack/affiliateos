package com.affiliateos.backend.tracking.web;

import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.platform.security.JwtTokenConstants;
import com.affiliateos.backend.tracking.application.ReconciliationRecomputeService;
import com.affiliateos.backend.tracking.application.TrackingViews.ReconciliationRunView;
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
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@AutoConfigureMockMvc
@Testcontainers
class ReconciliationRecomputeControllerPostgresIntegrationTests {

    private static final String TEST_JWT_KEY_ID = "affiliateos-local-2026";
    private static final String BASE = "/api/v1/workspaces/{workspaceId}/tracking/reconciliation";
    private static final String CUSTOMER_ID = "8562996950";
    private static final LocalDate DAY = LocalDate.parse("2026-12-29");
    private static final String BODY =
            "{\"dateFrom\":\"2026-12-29\",\"dateTo\":\"2026-12-29\"}";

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
    private ReconciliationRecomputeService recomputeService;

    @Test
    void shouldTriggerManualReconciliationRecomputeAndStayIdempotentForReads() throws Exception {
        Workspace workspace = createWorkspace("recompute-main");
        UUID ws = workspace.getId();
        UserAccount owner = createActiveUser("recompute-owner");
        createMembership(owner, workspace, "OWNER");
        UserAccount member = createActiveUser("recompute-member");
        createMembership(member, workspace, "MEMBER");
        Workspace other = createWorkspace("recompute-other");
        UserAccount otherOwner = createActiveUser("recompute-other-owner");
        createMembership(otherOwner, other, "OWNER");
        Graph graph = seedGraph(workspace, "ext-1");
        insertFxRate("USD", "CNY", "7.1", LocalDate.parse("2026-12-01"));
        insertMetric(ws, CUSTOMER_ID, "ext-1", DAY, 5000, 230, "160.00", "CNY");
        insertConversion(ws, graph.networkAccountId(), "conv-1", "APPROVED", "MATCHED",
                "9.60", "USD", Instant.parse("2026-12-29T10:00:00Z"), DAY, CUSTOMER_ID, "ext-1");

        // ---- manual trigger: synchronous 200 + run summary ----
        mockMvc.perform(post(BASE + "/recompute", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.runId").exists())
                .andExpect(jsonPath("$.trigger").value("MANUAL"))
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.windowFrom").value("2026-12-29"))
                .andExpect(jsonPath("$.windowTo").value("2026-12-29"))
                .andExpect(jsonPath("$.cellCount").value(1))
                .andExpect(jsonPath("$.flaggedCount").exists());

        UUID run1 = latestRun(ws);
        assertEquals("MANUAL", jdbcTemplate.queryForObject(
                "SELECT trigger FROM reconciliation_runs WHERE id = ?", String.class, run1));
        assertEquals("SUCCEEDED", jdbcTemplate.queryForObject(
                "SELECT status FROM reconciliation_runs WHERE id = ?", String.class, run1));
        assertEquals(1, count("SELECT COUNT(*) FROM reconciliation_records WHERE run_id = ?", run1));
        assertEquals(1, count(
                "SELECT COUNT(*) FROM audit_logs WHERE workspace_id = ? AND action = 'RECONCILIATION_RECOMPUTED' "
                        + "AND resource_type = 'RECONCILIATION_RUN' AND resource_id = ?", ws, run1.toString()));
        String metadata = jdbcTemplate.queryForObject(
                "SELECT metadata::text FROM audit_logs WHERE workspace_id = ? AND action = 'RECONCILIATION_RECOMPUTED' "
                        + "AND resource_id = ?", String.class, ws, run1.toString());
        assertTrue(metadata.contains("2026-12-29"), metadata);
        assertTrue(metadata.contains("cellCount"), metadata);

        // read API returns the synthesized reconciliation record (conversions approved 1, cost 160)
        mockMvc.perform(get("/api/v1/workspaces/{workspaceId}/reconciliation", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("dateFrom", "2026-12-29")
                        .param("dateTo", "2026-12-29"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].reportDate").value("2026-12-29"))
                .andExpect(jsonPath("$[0].conversionsApproved").value(1));

        // ---- repeated trigger on the same window: new run + new snapshot, stable read view ----
        mockMvc.perform(post(BASE + "/recompute", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
        UUID run2 = latestRun(ws);
        assertNotEquals(run1, run2);
        assertEquals(2, count("SELECT COUNT(*) FROM reconciliation_runs WHERE workspace_id = ? AND trigger = 'MANUAL'", ws));
        assertEquals(1, count("SELECT COUNT(*) FROM reconciliation_records WHERE run_id = ?", run2));
        mockMvc.perform(get("/api/v1/workspaces/{workspaceId}/reconciliation", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .param("dateFrom", "2026-12-29")
                        .param("dateTo", "2026-12-29"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].conversionsApproved").value(1));

        // ---- permissions / auth / validation ----
        mockMvc.perform(post(BASE + "/recompute", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(post(BASE + "/recompute", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(otherOwner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("WORKSPACE_ACCESS_DENIED"));
        mockMvc.perform(post(BASE + "/recompute", ws)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mockMvc.perform(post(BASE + "/recompute", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dateFrom\":\"2026-12-29\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(post(BASE + "/recompute", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dateFrom\":\"2026-12-30\",\"dateTo\":\"2026-12-29\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(post(BASE + "/recompute", ws)
                        .header(HttpHeaders.AUTHORIZATION, bearerToken(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dateFrom\":\"2025-12-29\",\"dateTo\":\"2026-12-30\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        // ---- concurrent triggers on the same workspace/window: serialised by the Workspace lock ----
        int runsBefore = count("SELECT COUNT(*) FROM reconciliation_runs WHERE workspace_id = ?", ws);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<ReconciliationRunView> results = Collections.synchronizedList(new ArrayList<>());
        List<Throwable> unexpected = Collections.synchronizedList(new ArrayList<>());
        for (int i = 0; i < 2; i++) {
            pool.submit(() -> {
                try {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    results.add(recomputeService.recompute(owner.getId(), ws, DAY, DAY));
                } catch (Throwable throwable) {
                    unexpected.add(throwable);
                }
            });
        }
        assertTrue(ready.await(10, TimeUnit.SECONDS));
        start.countDown();
        pool.shutdown();
        assertTrue(pool.awaitTermination(60, TimeUnit.SECONDS));
        assertTrue(unexpected.isEmpty(), unexpected.toString());
        assertEquals(2, results.size());
        assertNotEquals(results.get(0).runId(), results.get(1).runId());
        assertEquals(runsBefore + 2, count("SELECT COUNT(*) FROM reconciliation_runs WHERE workspace_id = ?", ws));
        assertEquals(1, count("SELECT COUNT(*) FROM reconciliation_records WHERE run_id = ?", results.get(0).runId()));
        assertEquals(1, count("SELECT COUNT(*) FROM reconciliation_records WHERE run_id = ?", results.get(1).runId()));
        assertEquals(2, count("SELECT COUNT(*) FROM reconciliation_runs WHERE workspace_id = ? AND status = 'SUCCEEDED' AND trigger = 'MANUAL'", ws) - runsBefore);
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
                        + "VALUES (?, ?, (SELECT id FROM traffic_sources WHERE code = 'GOOGLE_ADS'), ?, 'Recompute Campaign', ?, 'US')",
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
            LocalDate localDate,
            String externalAccountId,
            String externalCampaignId
    ) {
        jdbcTemplate.update(
                "INSERT INTO conversions (workspace_id, network_account_id, external_conversion_id, status, match_status, "
                        + "commission_amount, commission_currency, conversion_time, is_test, campaign_local_date, "
                        + "external_account_id, external_campaign_id, external_adgroup_id) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, false, ?, ?, ?, '')",
                workspaceId, networkAccountId, externalConversionId, status, matchStatus,
                new BigDecimal(commission), commissionCurrency, Timestamp.from(conversionTime),
                localDate, externalAccountId, externalCampaignId);
    }

    private void insertFxRate(String base, String quote, String rate, LocalDate effectiveFrom) {
        jdbcTemplate.update(
                "INSERT INTO fx_rates (base_currency, quote_currency, rate, effective_from, version, fetched_at, source) "
                        + "VALUES (?, ?, ?, ?, 1, now(), 'MANUAL') "
                        + "ON CONFLICT (base_currency, quote_currency, effective_from, version) DO NOTHING",
                base, quote, new BigDecimal(rate), effectiveFrom);
    }

    private UUID latestRun(UUID workspaceId) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM reconciliation_runs WHERE workspace_id = ? ORDER BY started_at DESC, id DESC LIMIT 1",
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
                new Workspace("RECOMPUTE " + prefix, prefix + "-" + UUID.randomUUID()));
    }

    private UserAccount createActiveUser(String prefix) {
        UserAccount user = new UserAccount(
                prefix + "-" + UUID.randomUUID() + "@example.test",
                "RECOMPUTE " + prefix,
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
                Path directory = Files.createTempDirectory("affiliateos-recompute-jwt-");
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
