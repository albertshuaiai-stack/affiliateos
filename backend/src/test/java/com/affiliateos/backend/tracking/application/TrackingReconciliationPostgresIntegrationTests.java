package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.domain.Offer;
import com.affiliateos.backend.affiliate.domain.Program;
import com.affiliateos.backend.affiliate.infrastructure.AffiliateNetworkRepository;
import com.affiliateos.backend.affiliate.infrastructure.NetworkAccountRepository;
import com.affiliateos.backend.affiliate.infrastructure.OfferRepository;
import com.affiliateos.backend.affiliate.infrastructure.ProgramRepository;
import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.automation.api.TaskContext;
import com.affiliateos.backend.automation.api.TaskResult;
import com.affiliateos.backend.automation.api.TaskStatus;
import com.affiliateos.backend.automation.application.ScheduledJobCatalogService;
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
import com.affiliateos.backend.tracking.application.TrackingViews.FreshnessScanResult;
import com.affiliateos.backend.tracking.application.TrackingViews.ReconciliationRecordView;
import com.affiliateos.backend.tracking.application.TrackingViews.ReconciliationRunView;
import com.affiliateos.backend.tracking.domain.AttributionLevel;
import com.affiliateos.backend.tracking.domain.Conversion;
import com.affiliateos.backend.tracking.domain.ConversionStatus;
import com.affiliateos.backend.tracking.domain.FxRate;
import com.affiliateos.backend.tracking.domain.FxSource;
import com.affiliateos.backend.tracking.domain.MatchStatus;
import com.affiliateos.backend.tracking.domain.ReconciliationRecord;
import com.affiliateos.backend.tracking.domain.ReconciliationTrigger;
import com.affiliateos.backend.tracking.infrastructure.ConversionRepository;
import com.affiliateos.backend.tracking.infrastructure.FxRateRepository;
import com.affiliateos.backend.tracking.infrastructure.ReconciliationRecordRepository;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 4.6.4: reconciliation snapshots (formula v2 facts), query/groupBy, freshness scan and the 4.9 task handler. */
@SpringBootTest(properties = "management.health.redis.enabled=false")
@Testcontainers
class TrackingReconciliationPostgresIntegrationTests {

    private static final String CUSTOMER = "1234567890";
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
    @Autowired
    private GoogleAdsMetricsPushService metricsPushService;
    @Autowired
    private ReconciliationService reconciliationService;
    @Autowired
    private FreshnessService freshnessService;
    @Autowired
    private TrackingReconciliationTaskHandler taskHandler;
    @Autowired
    private ScheduledJobCatalogService catalogService;
    @Autowired
    private ConversionRepository conversionRepository;
    @Autowired
    private FxRateRepository fxRateRepository;
    @Autowired
    private ReconciliationRecordRepository recordRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void shouldComputeReconciliationSnapshotsQueryThemAndRunTheScheduledTask() throws Exception {
        Instant now = Instant.now();
        ZoneId zone = ZoneId.of(TIMEZONE);
        LocalDate today = LocalDate.now(zone);
        LocalDate dayBefore = today.minusDays(2);
        LocalDate partialDay = today.minusDays(3);
        LocalDate fxDate = dayBefore.minusDays(5);

        Workspace workspace = workspaceRepository.saveAndFlush(new Workspace("Recon", "rc-" + UUID.randomUUID()));
        UserAccount owner = user("owner");
        membership(owner, workspace, "OWNER");
        UserAccount member = user("member");
        membership(member, workspace, "MEMBER");
        UUID networkId = networkRepository.findByCode("bonusarrive").orElseThrow().getId();
        NetworkAccount account = networkAccountRepository.saveAndFlush(NetworkAccount.create(
                workspace.getId(), networkId, "Network account " + UUID.randomUUID(),
                "publisher-" + UUID.randomUUID().toString().substring(0, 8), "bonusarrive", "v1", null));
        Program program = programRepository.saveAndFlush(Program.create(
                workspace.getId(), account.getId(), null, "Program " + UUID.randomUUID(), null, null, null, null, null));
        Offer offer = offerRepository.saveAndFlush(Offer.create(
                workspace.getId(), program.getId(), null, "Offer", null, "https://brand.example/landing",
                "https://www.bonusarrive.com/link?ad=1&c=2&url=", null, List.of("US"), null, "USD", null, null, null));
        UUID trafficSourceId = trafficSourceRepository.findByCode("GOOGLE_ADS").orElseThrow().getId();
        String suffix = UUID.randomUUID().toString().substring(0, 6);
        Campaign campaign = campaignRepository.saveAndFlush(Campaign.create(
                workspace.getId(), trafficSourceId, offer.getId(), "Campaign " + suffix, "rc-" + suffix, null, "US",
                null, null, null, TargetType.NONE, null, null, null, null, null, null));
        AdGroup adGroup = adGroupRepository.saveAndFlush(AdGroup.create(workspace.getId(), campaign.getId(), "Main"));
        mappingRepository.saveAndFlush(CampaignAdMapping.create(
                workspace.getId(), "GOOGLE_ADS", CUSTOMER, "111", "222", "", campaign.getId(), adGroup.getId(),
                null, offer.getId(), "US"));
        mappingRepository.saveAndFlush(CampaignAdMapping.create(
                workspace.getId(), "GOOGLE_ADS", CUSTOMER, "111", "", "", campaign.getId(), null, null,
                offer.getId(), "US"));
        String token = "rc-" + UUID.randomUUID();
        trafficSourceAccountRepository.saveAndFlush(TrafficSourceAccount.create(
                workspace.getId(), "GOOGLE_ADS", CUSTOMER, "Main", CURRENCY, TIMEZONE,
                TrackingHashes.sha256Hex(token), null));
        FxRate fx = fxRateRepository.saveAndFlush(FxRate.create("USD", "CNY", new BigDecimal("7.10000000"),
                fxDate, 1, now.minusSeconds(86400), FxSource.MANUAL, null, now.minusSeconds(86400)));

        // metrics: full coverage for dayBefore (COMPLETE), only the adgroup row for partialDay (PARTIAL)
        push(token, UUID.randomUUID(), "[" + row("111", "222", dayBefore, 5000, 230, "160.00") + ","
                + row("111", null, dayBefore, 5000, 230, "160.00") + "]");
        push(token, UUID.randomUUID(), "[" + row("111", "222", partialDay, 100, 10, "5.00") + "]");

        // conversions: pending + approved + rejected + reversed? (reversed would flag STATUS_RESTATED; separate day)
        conversion(workspace, account, "B1", ConversionStatus.PENDING, "9.60", false, dayBefore, now);
        conversion(workspace, account, "B2", ConversionStatus.APPROVED, "9.60", false, dayBefore, now);
        conversion(workspace, account, "B3", ConversionStatus.REJECTED, "9.60", false, dayBefore, now);
        conversion(workspace, account, "BT", ConversionStatus.APPROVED, "9.60", true, dayBefore, now);
        Conversion unmatched = Conversion.create(workspace.getId(), account.getId(), "BU", null,
                ConversionStatus.PENDING, new BigDecimal("120.00"), "USD", new BigDecimal("9.60"), "USD", now,
                null, null, false, null, now);
        conversionRepository.saveAndFlush(unmatched);

        ReconciliationRunView run = reconciliationService.recompute(
                workspace.getId(), dayBefore, dayBefore, ReconciliationTrigger.MANUAL, null);
        assertEquals("SUCCEEDED", run.status());
        assertEquals(2, run.cellCount());
        List<ReconciliationRecord> rows = recordRepository
                .findAllByWorkspaceIdAndReportDateBetweenOrderByReportDateDescAsOfDesc(
                        workspace.getId(), dayBefore, dayBefore);
        assertEquals(2, rows.size());
        // P1-1: reconciliation.completed published in the same transaction as the run
        assertEquals(1, count("SELECT COUNT(*) FROM outbox_events WHERE workspace_id = ? AND event_type = 'tracking.reconciliation.completed'",
                workspace.getId()));
        Map<String, Object> outbox = jdbcTemplate.queryForMap(
                "SELECT aggregate_type, aggregate_id, dedupe_key, payload::text AS payload FROM outbox_events "
                        + "WHERE workspace_id = ? AND event_type = 'tracking.reconciliation.completed'", workspace.getId());
        assertEquals("RECONCILIATION_RUN", outbox.get("aggregate_type"));
        assertEquals(run.runId().toString(), outbox.get("aggregate_id"));
        assertEquals("reconciliation.completed:" + run.runId(), outbox.get("dedupe_key"));
        // jsonb text output uses spaces after ":" and ","; normalize before substring checks
        String outboxPayload = ((String) outbox.get("payload")).replaceAll("\\s", "");
        assertTrue(outboxPayload.contains("\"cells\":2"), outboxPayload);
        assertTrue(outboxPayload.contains("\"workspaceId\":\"" + workspace.getId() + "\""), outboxPayload);
        assertTrue(outboxPayload.contains("\"trigger\":\"MANUAL\""), outboxPayload);
        assertTrue(outboxPayload.contains("\"status\":\"SUCCEEDED\""), outboxPayload);
        ReconciliationRecord adGroupRow = rows.stream().filter(r -> "222".equals(r.getGoogleAdsAdgroupId())).findFirst().orElseThrow();
        assertEquals("CNY", adGroupRow.getCostCurrency());
        assertEquals(230L, adGroupRow.getClicks());
        assertEquals(5000L, adGroupRow.getImpressions());
        assertEquals(0, new BigDecimal("160.00").compareTo(adGroupRow.getCostAmount()));
        assertEquals(1, adGroupRow.getConversionsPending());
        assertEquals(1, adGroupRow.getConversionsApproved());
        assertEquals(1, adGroupRow.getConversionsRejected());
        assertEquals(0, adGroupRow.getConversionsReversed());
        assertEquals(0, new BigDecimal("9.60").compareTo(adGroupRow.getCommissionApproved()));
        assertEquals("USD", adGroupRow.getCommissionCurrency());
        // fx: 9.60 * 7.1 = 68.16 (fx_rates effective_from <= date, fetched_at <= as_of, max version)
        assertEquals(0, new BigDecimal("7.1").compareTo(adGroupRow.getFxRate()));
        assertEquals("MANUAL", adGroupRow.getFxSource());
        assertEquals(fxDate, adGroupRow.getFxEffectiveDate());
        assertEquals(1, adGroupRow.getFxVersion());
        assertEquals(0, new BigDecimal("68.16").compareTo(adGroupRow.getCommissionApprovedNormalized()));
        assertEquals(new BigDecimal("0.426000"), adGroupRow.getRoas());
        assertEquals(new BigDecimal("0.296348"), adGroupRow.getEpc());
        assertEquals(new BigDecimal("160.000000"), adGroupRow.getCpa());
        assertEquals(new BigDecimal("0.004348"), adGroupRow.getConversionRate());
        assertEquals("PROVISIONAL", adGroupRow.getStatus().name());
        assertEquals("v1", adGroupRow.getAttributionModelVersion());
        assertEquals("v2", adGroupRow.getMetricFormulaVersion());
        assertEquals("COMPLETE", adGroupRow.getCompleteness().name());
        assertNotNull(adGroupRow.getFreshnessAt());
        assertTrue(adGroupRow.getFlags().isEmpty(), "unexpected flags: " + adGroupRow.getFlags());
        assertEquals(campaign.getId(), adGroupRow.getCampaignId());
        assertEquals(adGroup.getId(), adGroupRow.getAdgroupId());
        assertEquals(offer.getId(), adGroupRow.getOfferId());
        ReconciliationRecord campaignRow = rows.stream().filter(r -> "".equals(r.getGoogleAdsAdgroupId())).findFirst().orElseThrow();
        assertEquals(0, campaignRow.getConversionsApproved());
        // clicks > 0 and approved = 0 -> CVR 0 (not null); CPA is null (approved = 0); ROAS 0 (zero commission)
        assertEquals(new BigDecimal("0.000000"), campaignRow.getConversionRate());
        assertNull(campaignRow.getCpa());
        assertEquals(new BigDecimal("0.000000"), campaignRow.getRoas());

        // partial day: missing campaign-level metric row -> PARTIAL_DAY flag, flagged count 1
        ReconciliationRunView partialRun = reconciliationService.recompute(
                workspace.getId(), partialDay, partialDay, ReconciliationTrigger.MANUAL, null);
        assertEquals(1, partialRun.cellCount());
        assertEquals(1, partialRun.flaggedCount());
        ReconciliationRecord partialRow = recordRepository
                .findAllByWorkspaceIdAndReportDateBetweenOrderByReportDateDescAsOfDesc(
                        workspace.getId(), partialDay, partialDay).get(0);
        assertTrue(partialRow.getFlags().contains("PARTIAL_DAY"));

        // query: owner only; default latest as_of per cell; asOf filter; groupBy=campaign aggregation
        List<ReconciliationRecordView> cellView = reconciliationService.query(
                workspace.getId(), owner.getId(), null, null, dayBefore, dayBefore, null, null);
        assertEquals(2, cellView.size());
        List<ReconciliationRecordView> aggregated = reconciliationService.query(
                workspace.getId(), owner.getId(), null, null, dayBefore, dayBefore, null, "campaign");
        assertEquals(1, aggregated.size());
        ReconciliationRecordView total = aggregated.get(0);
        assertEquals("campaign", total.groupBy());
        assertEquals(460L, total.clicks());
        assertEquals(10000L, total.impressions());
        assertEquals(0, new BigDecimal("320.00").compareTo(total.costAmount()));
        assertEquals(1, total.conversionsApproved());
        assertEquals(0, new BigDecimal("68.16").compareTo(total.commissionApprovedNormalized()));
        assertEquals(new BigDecimal("0.213000"), total.roas());
        assertEquals(new BigDecimal("0.148174"), total.epc());
        assertEquals(new BigDecimal("320.000000"), total.cpa());
        assertEquals(new BigDecimal("0.002174"), total.conversionRate());
        assertTrue(reconciliationService.query(workspace.getId(), owner.getId(), null, null, dayBefore, dayBefore,
                now.minusSeconds(3600), null).isEmpty());
        assertTrue(reconciliationService.query(workspace.getId(), owner.getId(), campaign.getId(), offer.getId(),
                dayBefore, dayBefore, null, "cell").size() == 2);
        // P2-2: adgroup grouping keys on the internal adgroupId (campaign-level cell has none -> separate row)
        List<ReconciliationRecordView> byAdgroup = reconciliationService.query(
                workspace.getId(), owner.getId(), null, null, dayBefore, dayBefore, null, "adgroup");
        assertEquals(2, byAdgroup.size());
        assertTrue(byAdgroup.stream().anyMatch(v -> !v.flags().isEmpty() || v.conversionsApproved() == 1));
        assertThrows(RuntimeException.class, () -> reconciliationService.query(
                workspace.getId(), member.getId(), null, null, dayBefore, dayBefore, null, null));
        assertThrows(RuntimeException.class, () -> reconciliationService.query(
                workspace.getId(), owner.getId(), null, null, dayBefore, dayBefore, null, "bogus"));

        // 4.9 task handler + explicit catalog ensure
        assertTrue(catalogService.ensureJobsForWorkspace(workspace.getId()) >= 1);
        assertTrue(count("SELECT COUNT(*) FROM scheduled_jobs WHERE workspace_id = ?", workspace.getId()) >= 1);
        TaskResult handled = taskHandler.execute(new TaskContext(UUID.randomUUID(), workspace.getId(),
                TrackingReconciliationTaskHandler.TASK_TYPE,
                jsonMapper.valueToTree(Map.of("dateFrom", dayBefore.toString(), "dateTo", dayBefore.toString())),
                1, 3, now.plusSeconds(300), "idem-1"));
        assertEquals(TaskStatus.SUCCEEDED, handled.status());
        assertEquals(2, handled.outputSummary().get("cells").asInt());
        assertTrue(handled.outputSummary().get("runId").asString().length() > 10);
        TaskResult defaultWindow = taskHandler.execute(new TaskContext(UUID.randomUUID(), workspace.getId(),
                TrackingReconciliationTaskHandler.TASK_TYPE, jsonMapper.valueToTree(Map.of("windowDays", 2)),
                1, 3, now.plusSeconds(300), "idem-2"));
        assertEquals(TaskStatus.SUCCEEDED, defaultWindow.status());
        TaskResult invalid = taskHandler.execute(new TaskContext(UUID.randomUUID(), workspace.getId(),
                TrackingReconciliationTaskHandler.TASK_TYPE,
                jsonMapper.valueToTree(Map.of("dateFrom", dayBefore.toString())),
                1, 3, now.plusSeconds(300), "idem-3"));
        assertEquals(TaskStatus.FAILED, invalid.status());
        assertEquals("INVALID_CONFIG", invalid.errorCode());

        // freshness threshold scan: FRESH -> STALE (>1h) -> DISCONNECTED (>24h) -> FRESH on recovery
        updateLastSuccess(workspace.getId(), now.minusSeconds(7200));
        FreshnessScanResult stale = freshnessService.scan(workspace.getId());
        assertEquals(1, stale.stale());
        assertEquals("STALE", stringQuery("SELECT status FROM data_sync_state WHERE workspace_id = ?", workspace.getId()));
        assertEquals(1, count("SELECT COUNT(*) FROM data_quality_events WHERE workspace_id = ? AND code = 'STALE_FEED'", workspace.getId()));
        // P2-3: a second scan while still STALE on the same UTC day keeps exactly one quality event
        FreshnessScanResult staleAgain = freshnessService.scan(workspace.getId());
        assertEquals(1, staleAgain.stale());
        assertEquals(1, count("SELECT COUNT(*) FROM data_quality_events WHERE workspace_id = ? AND code = 'STALE_FEED'", workspace.getId()));
        updateLastSuccess(workspace.getId(), now.minusSeconds(25 * 3600));
        FreshnessScanResult disconnected = freshnessService.scan(workspace.getId());
        assertEquals(1, disconnected.disconnected());
        assertEquals("DISCONNECTED", stringQuery("SELECT status FROM data_sync_state WHERE workspace_id = ?", workspace.getId()));
        assertTrue(count("SELECT COUNT(*) FROM data_quality_events WHERE workspace_id = ? AND code = 'DISCONNECTED_ACCOUNT'", workspace.getId()) >= 1);
        updateLastSuccess(workspace.getId(), now);
        FreshnessScanResult fresh = freshnessService.scan(workspace.getId());
        assertEquals(1, fresh.fresh());
        assertEquals("FRESH", stringQuery("SELECT status FROM data_sync_state WHERE workspace_id = ?", workspace.getId()));
    }

    private void updateLastSuccess(UUID workspaceId, Instant instant) {
        jdbcTemplate.update("UPDATE data_sync_state SET last_success_at = ? WHERE workspace_id = ?",
                java.sql.Timestamp.from(instant), workspaceId);
    }

    private void push(String token, UUID batchId, String rowsJson) {
        String json = "{\"customerId\":\"" + CUSTOMER + "\",\"batchId\":\"" + batchId + "\",\"currency\":\""
                + CURRENCY + "\",\"timezone\":\"" + TIMEZONE + "\",\"rows\":" + rowsJson + "}";
        MetricsPushResponse response = metricsPushService.push(token, json.getBytes(StandardCharsets.UTF_8));
        assertEquals(0, response.rejected());
    }

    private static String row(String campaignId, String adGroupId, LocalDate date, long impressions, long clicks,
                              String cost) {
        String adGroupPart = adGroupId == null ? "" : "\"adgroupId\":\"" + adGroupId + "\",";
        return "{\"campaignId\":\"" + campaignId + "\"," + adGroupPart + "\"date\":\"" + date
                + "\",\"impressions\":" + impressions + ",\"clicks\":" + clicks + ",\"cost\":\"" + cost + "\"}";
    }

    private Conversion conversion(Workspace workspace, NetworkAccount account, String externalId,
                                  ConversionStatus status, String commission, boolean isTest, LocalDate localDate,
                                  Instant now) {
        Conversion conversion = Conversion.create(workspace.getId(), account.getId(), externalId, null, status,
                new BigDecimal("120.00"), "USD", new BigDecimal(commission), "USD", now, "111_" + CUSTOMER,
                "222_Cj0_x", isTest, null, now);
        conversion.applyAttribution("GOOGLE_ADS", CUSTOMER, "111", "222", "", "Cj0_x", null, null, null,
                MatchStatus.MATCHED, AttributionLevel.CLICK, 1, "v1", localDate, now);
        return conversionRepository.saveAndFlush(conversion);
    }

    private UserAccount user(String prefix) {
        UserAccount user = new UserAccount(prefix + "-" + UUID.randomUUID() + "@example.test", "Recon " + prefix,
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

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private String stringQuery(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, String.class, args);
    }
}
