package com.affiliateos.backend.tracking.infrastructure;

import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.domain.Offer;
import com.affiliateos.backend.affiliate.domain.Program;
import com.affiliateos.backend.affiliate.infrastructure.AffiliateNetworkRepository;
import com.affiliateos.backend.affiliate.infrastructure.NetworkAccountRepository;
import com.affiliateos.backend.affiliate.infrastructure.OfferRepository;
import com.affiliateos.backend.affiliate.infrastructure.ProgramRepository;
import com.affiliateos.backend.campaign.domain.Ad;
import com.affiliateos.backend.campaign.domain.AdGroup;
import com.affiliateos.backend.campaign.domain.Campaign;
import com.affiliateos.backend.campaign.domain.TargetType;
import com.affiliateos.backend.campaign.domain.TrafficSourceAccount;
import com.affiliateos.backend.campaign.infrastructure.AdGroupRepository;
import com.affiliateos.backend.campaign.infrastructure.AdRepository;
import com.affiliateos.backend.campaign.infrastructure.CampaignRepository;
import com.affiliateos.backend.campaign.infrastructure.TrafficSourceAccountRepository;
import com.affiliateos.backend.campaign.infrastructure.TrafficSourceRepository;
import com.affiliateos.backend.tracking.domain.AttributionLevel;
import com.affiliateos.backend.tracking.domain.AttributionMethod;
import com.affiliateos.backend.tracking.domain.AttributionRecord;
import com.affiliateos.backend.tracking.domain.AttributionStatus;
import com.affiliateos.backend.tracking.domain.CompletenessState;
import com.affiliateos.backend.tracking.domain.Conversion;
import com.affiliateos.backend.tracking.domain.ConversionStatus;
import com.affiliateos.backend.tracking.domain.ConversionStatusHistory;
import com.affiliateos.backend.tracking.domain.DataQualityEvent;
import com.affiliateos.backend.tracking.domain.DataSyncState;
import com.affiliateos.backend.tracking.domain.FxRate;
import com.affiliateos.backend.tracking.domain.FxSource;
import com.affiliateos.backend.tracking.domain.GoogleAdsDailyMetric;
import com.affiliateos.backend.tracking.domain.GoogleAdsMetricBatch;
import com.affiliateos.backend.tracking.domain.MatchStatus;
import com.affiliateos.backend.tracking.domain.MetricBatchKind;
import com.affiliateos.backend.tracking.domain.MetricBatchStatus;
import com.affiliateos.backend.tracking.domain.MetricDayState;
import com.affiliateos.backend.tracking.domain.MetricSource;
import com.affiliateos.backend.tracking.domain.QualityFlag;
import com.affiliateos.backend.tracking.domain.QualitySeverity;
import com.affiliateos.backend.tracking.domain.ReconciliationDataState;
import com.affiliateos.backend.tracking.domain.ReconciliationRecord;
import com.affiliateos.backend.tracking.domain.ReconciliationRun;
import com.affiliateos.backend.tracking.domain.ReconciliationRunStatus;
import com.affiliateos.backend.tracking.domain.ReconciliationTrigger;
import com.affiliateos.backend.tracking.domain.SyncStatus;
import com.affiliateos.backend.tracking.domain.WebhookAuthResult;
import com.affiliateos.backend.tracking.domain.WebhookEvent;
import com.affiliateos.backend.tracking.domain.WebhookProcessingStatus;
import com.affiliateos.backend.tracking.domain.WebhookSourceType;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "management.health.redis.enabled=false")
@Testcontainers
class TrackingFoundationPostgresIntegrationTests {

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
    private AffiliateNetworkRepository networkRepository;

    @Autowired
    private NetworkAccountRepository networkAccountRepository;

    @Autowired
    private TrafficSourceRepository trafficSourceRepository;

    @Autowired
    private TrafficSourceAccountRepository trafficSourceAccountRepository;

    @Autowired
    private WebhookEventRepository webhookEventRepository;

    @Autowired
    private ConversionRepository conversionRepository;

    @Autowired
    private ConversionStatusHistoryRepository historyRepository;

    @Autowired
    private AttributionRecordRepository attributionRepository;

    @Autowired
    private GoogleAdsMetricBatchRepository batchRepository;

    @Autowired
    private GoogleAdsDailyMetricRepository metricRepository;

    @Autowired
    private FxRateRepository fxRateRepository;

    @Autowired
    private ReconciliationRunRepository runRepository;

    @Autowired
    private ReconciliationRecordRepository recordRepository;

    @Autowired
    private DataSyncStateRepository syncStateRepository;

    @Autowired
    private MetricDayStateRepository dayStateRepository;

    @Autowired
    private DataQualityEventRepository qualityEventRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ProgramRepository programRepository;

    @Autowired
    private OfferRepository offerRepository;

    @Autowired
    private CampaignRepository campaignRepository;

    @Autowired
    private AdGroupRepository adGroupRepository;

    @Autowired
    private AdRepository adRepository;

    private static final Instant NOW = Instant.parse("2026-12-30T02:00:00Z");

    @Test
    void shouldPersistTrackingFoundationWithVersioningScopingAndBigNumbers() {
        Fixture fx = fixture();
        Fixture other = fixture();

        WebhookEvent event = webhookEventRepository.saveAndFlush(WebhookEvent.create(
                fx.workspace.getId(), fx.account.getId(), WebhookSourceType.AFFILIATE_POSTBACK,
                "a".repeat(64), WebhookAuthResult.OK, WebhookProcessingStatus.PROCESSED,
                "application/json", "203.0.113.7", Map.of("orderId", "B123", "status", "pending"), NOW));
        assertTrue(webhookEventRepository.findByIdAndWorkspaceId(event.getId(), fx.workspace.getId())
                .orElseThrow().getRemoteIp().startsWith("203.0.113.7"));
        assertTrue(webhookEventRepository.findByIdAndWorkspaceId(event.getId(), other.workspace.getId()).isEmpty());

        Conversion conversion = conversionRepository.saveAndFlush(Conversion.create(
                fx.workspace.getId(), fx.account.getId(), "B123", "ORDER-1", ConversionStatus.PENDING,
                new BigDecimal("120.000000"), "USD", new BigDecimal("9.600000"), "USD", NOW.minusSeconds(300),
                "111_1234567890", "222_Cj0KCQ_x", false, event.getId(), NOW));
        assertTrue(conversion.changeStatus(ConversionStatus.APPROVED, NOW.plusSeconds(60)));
        conversionRepository.saveAndFlush(conversion);
        ConversionStatusHistory history = historyRepository.saveAndFlush(ConversionStatusHistory.create(
                fx.workspace.getId(), conversion.getId(), ConversionStatus.PENDING, ConversionStatus.APPROVED,
                event.getId(), "platform approved", NOW, NOW.plusSeconds(60)));
        assertNotNull(history.getId());
        assertEquals(1, historyRepository.findAllByWorkspaceIdAndConversionIdOrderByCreatedAtAsc(
                fx.workspace.getId(), conversion.getId()).size());
        assertTrue(conversionRepository.findByNetworkAccountIdAndExternalConversionId(
                other.account.getId(), "B123").isEmpty());

        AttributionRecord v1 = attributionRepository.saveAndFlush(AttributionRecord.create(
                fx.workspace.getId(), conversion.getId(), fx.account.getId(), "GOOGLE_ADS", "", "", "", "", null,
                null, null, null, null, AttributionLevel.NONE, AttributionStatus.UNMATCHED,
                AttributionMethod.PLATFORM_LAST_CLICK_SUBID, "platform", "v1", 1, true, "R3-01-v1",
                "111_9876543210", "222_Cj0", null, null, null, NOW));
        v1.deactivate(NOW.plusSeconds(30));
        attributionRepository.saveAndFlush(v1);
        AttributionRecord v2 = attributionRepository.saveAndFlush(AttributionRecord.create(
                fx.workspace.getId(), conversion.getId(), fx.account.getId(), "GOOGLE_ADS", "1234567890",
                "111", "222", "", "Cj0KCQ_x", null, null, null, null, AttributionLevel.CLICK,
                AttributionStatus.PARTIAL, AttributionMethod.PLATFORM_LAST_CLICK_SUBID, "platform", "v1", 2, true,
                "R3-01-v1", "111_1234567890", "222_Cj0KCQ_x", Map.of("sub3id", "x"), "v1",
                NOW.plusSeconds(30), NOW.plusSeconds(30)));
        AttributionRecord current = attributionRepository
                .findByWorkspaceIdAndConversionIdAndCurrentTrue(fx.workspace.getId(), conversion.getId())
                .orElseThrow();
        assertEquals(2, current.getAttributionVersion());
        assertEquals(2, attributionRepository.findAllByWorkspaceIdAndConversionIdOrderByAttributionVersionDesc(
                fx.workspace.getId(), conversion.getId()).size());
        assertTrue(attributionRepository.findByIdAndWorkspaceId(v2.getId(), other.workspace.getId()).isEmpty());

        UUID batchId = UUID.randomUUID();
        GoogleAdsMetricBatch batch = batchRepository.saveAndFlush(GoogleAdsMetricBatch.create(
                fx.workspace.getId(), fx.tsa.getId(), batchId,
                2, 2, 0, 2, MetricBatchStatus.PROCESSED, MetricBatchKind.PUSH,
                LocalDate.of(2026, 12, 29), LocalDate.of(2026, 12, 29), null, "b".repeat(64), NOW));
        long hugeClicks = 9_007_199_254_740_993L;
        GoogleAdsDailyMetric campaignRow = metricRepository.saveAndFlush(GoogleAdsDailyMetric.create(
                fx.workspace.getId(), fx.tsa.getId(), "1234567890", "111", "", LocalDate.of(2026, 12, 29),
                5000L, 230L, new BigDecimal("160.000000"), "CNY", MetricSource.ADS_FRONT_PUSH, null, NOW));
        GoogleAdsDailyMetric adGroupRow = metricRepository.saveAndFlush(GoogleAdsDailyMetric.create(
                fx.workspace.getId(), fx.tsa.getId(), "1234567890", "111", "222", LocalDate.of(2026, 12, 29),
                8000L, hugeClicks, new BigDecimal("0.123456"), "CNY", MetricSource.ADS_FRONT_PUSH, null, NOW));
        GoogleAdsDailyMetric found = metricRepository
                .findByWorkspaceIdAndGoogleAdsCustomerIdAndGoogleAdsCampaignIdAndGoogleAdsAdgroupIdAndReportDate(
                        fx.workspace.getId(), "1234567890", "111", "222", LocalDate.of(2026, 12, 29)).orElseThrow();
        assertEquals(hugeClicks, found.getClicks());
        assertEquals(new BigDecimal("0.123456"), found.getCost());
        assertEquals("", campaignRow.getGoogleAdsAdgroupId());
        assertEquals(adGroupRow.getId(), found.getId());
        assertTrue(metricRepository.findByIdAndWorkspaceId(campaignRow.getId(), other.workspace.getId()).isEmpty());

        FxRate v1Rate = fxRateRepository.saveAndFlush(FxRate.create("USD", "CNY", new BigDecimal("7.10000000"),
                LocalDate.of(2026, 12, 1), 1, NOW.minusSeconds(86400), FxSource.MANUAL, null, NOW.minusSeconds(86400)));
        fxRateRepository.saveAndFlush(FxRate.create("USD", "CNY", new BigDecimal("7.20000000"),
                LocalDate.of(2026, 12, 15), 2, NOW, FxSource.MANUAL, null, NOW));
        FxRate selected = fxRateRepository
                .findFirstByBaseCurrencyAndQuoteCurrencyAndEffectiveFromLessThanEqualAndFetchedAtLessThanEqualOrderByVersionDesc(
                        "USD", "CNY", LocalDate.of(2026, 12, 29), NOW).orElseThrow();
        assertEquals(2, selected.getVersion());
        assertEquals(new BigDecimal("7.20000000"), selected.getRate());
        FxRate earlierAsOf = fxRateRepository
                .findFirstByBaseCurrencyAndQuoteCurrencyAndEffectiveFromLessThanEqualAndFetchedAtLessThanEqualOrderByVersionDesc(
                        "USD", "CNY", LocalDate.of(2026, 12, 29), NOW.minusSeconds(3600)).orElseThrow();
        assertEquals(1, earlierAsOf.getVersion());
        assertEquals(LocalDate.of(2026, 12, 1), earlierAsOf.getEffectiveFrom());
        assertNotNull(v1Rate.getId());
        // effective_from boundary: the first effective day selects v1; the day before selects nothing
        assertEquals(1, fxRateRepository
                .findFirstByBaseCurrencyAndQuoteCurrencyAndEffectiveFromLessThanEqualAndFetchedAtLessThanEqualOrderByVersionDesc(
                        "USD", "CNY", LocalDate.of(2026, 12, 1), NOW).orElseThrow().getVersion());
        assertTrue(fxRateRepository
                .findFirstByBaseCurrencyAndQuoteCurrencyAndEffectiveFromLessThanEqualAndFetchedAtLessThanEqualOrderByVersionDesc(
                        "USD", "CNY", LocalDate.of(2026, 11, 30), NOW).isEmpty());
        // fetched_at boundary: a rate fetched after as_of is invisible; equality is visible
        fxRateRepository.saveAndFlush(FxRate.create("EUR", "CNY", new BigDecimal("7.80000000"),
                LocalDate.of(2026, 12, 10), 1, NOW.minusSeconds(100), FxSource.MANUAL, null, NOW.minusSeconds(100)));
        fxRateRepository.saveAndFlush(FxRate.create("EUR", "CNY", new BigDecimal("7.90000000"),
                LocalDate.of(2026, 12, 20), 2, NOW.minusSeconds(50), FxSource.MANUAL, null, NOW.minusSeconds(50)));
        assertEquals(1, fxRateRepository
                .findFirstByBaseCurrencyAndQuoteCurrencyAndEffectiveFromLessThanEqualAndFetchedAtLessThanEqualOrderByVersionDesc(
                        "EUR", "CNY", LocalDate.of(2026, 12, 15), NOW).orElseThrow().getVersion());
        assertEquals(2, fxRateRepository
                .findFirstByBaseCurrencyAndQuoteCurrencyAndEffectiveFromLessThanEqualAndFetchedAtLessThanEqualOrderByVersionDesc(
                        "EUR", "CNY", LocalDate.of(2026, 12, 20), NOW.minusSeconds(50)).orElseThrow().getVersion());
        // v2 is not yet visible at as_of (fetched later); the earlier v1 row stays selected
        assertEquals(1, fxRateRepository
                .findFirstByBaseCurrencyAndQuoteCurrencyAndEffectiveFromLessThanEqualAndFetchedAtLessThanEqualOrderByVersionDesc(
                        "EUR", "CNY", LocalDate.of(2026, 12, 20), NOW.minusSeconds(60)).orElseThrow().getVersion());

        ReconciliationRun run = runRepository.saveAndFlush(ReconciliationRun.start(fx.workspace.getId(),
                LocalDate.of(2026, 12, 29), LocalDate.of(2026, 12, 29), NOW, ReconciliationTrigger.MANUAL, NOW));
        ReconciliationRecord record = recordRepository.saveAndFlush(ReconciliationRecord.create(
                fx.workspace.getId(), run.getId(), "1234567890", fx.tsa.getId(), "111", "222",
                null, null, null, LocalDate.of(2026, 12, 29), "CNY", 230L, 5000L, new BigDecimal("160.000000"),
                0, 1, 0, 0, BigDecimal.ZERO, new BigDecimal("9.600000"), BigDecimal.ZERO, BigDecimal.ZERO,
                "USD", new BigDecimal("68.160000"), new BigDecimal("7.10000000"), "MANUAL",
                LocalDate.of(2026, 12, 1), 1, new BigDecimal("0.426000"), new BigDecimal("0.296348"),
                new BigDecimal("160.000000"), new BigDecimal("0.004348"), ReconciliationDataState.PROVISIONAL,
                ReconciliationDataState.PROVISIONAL, "v1", "v2", NOW.minusSeconds(60), CompletenessState.PROVISIONAL,
                List.of(), List.of(), NOW, NOW));
        ReconciliationRecord loaded = recordRepository.findByIdAndWorkspaceId(record.getId(), fx.workspace.getId())
                .orElseThrow();
        assertEquals(1, loaded.getFxVersion());
        assertEquals("v2", loaded.getMetricFormulaVersion());
        assertEquals(List.of(), loaded.getFlags());
        run.complete(1, 0, NOW.plusSeconds(5));
        runRepository.saveAndFlush(run);
        assertEquals(ReconciliationRunStatus.SUCCEEDED,
                runRepository.findByIdAndWorkspaceId(run.getId(), fx.workspace.getId()).orElseThrow().getStatus());
        assertTrue(recordRepository.findByIdAndWorkspaceId(record.getId(), other.workspace.getId()).isEmpty());

        DataSyncState sync = syncStateRepository.saveAndFlush(DataSyncState.create(fx.workspace.getId(),
                "GOOGLE_ADS", fx.tsa.getId(), 1800, 3600, NOW));
        // last_push_batch_id references the batch ROW id (composite FK -> google_ads_metric_batches.id)
        sync.recordSuccess(batch.getId(), LocalDate.of(2026, 12, 29), NOW.plusSeconds(5));
        sync.changeStatus(SyncStatus.FRESH, NOW.plusSeconds(5));
        syncStateRepository.saveAndFlush(sync);
        assertEquals(SyncStatus.FRESH, syncStateRepository
                .findByWorkspaceIdAndTrafficSourceAccountId(fx.workspace.getId(), fx.tsa.getId()).orElseThrow()
                .getStatus());

        LocalDate day = LocalDate.of(2026, 12, 29);
        MetricDayState dayState = dayStateRepository.saveAndFlush(MetricDayState.create(fx.workspace.getId(),
                "GOOGLE_ADS", fx.tsa.getId(), day, NOW.plusSeconds(100800L), NOW));
        dayState.recompute(1, 1, List.of(), NOW.plusSeconds(100800L), NOW.plusSeconds(97200L));
        assertEquals(CompletenessState.PROVISIONAL, dayState.getState());
        dayState.recompute(1, 1, List.of(), NOW.plusSeconds(100800L), NOW.plusSeconds(104400L));
        dayState.setQualityFlag(QualityFlag.OK);
        dayStateRepository.saveAndFlush(dayState);
        assertEquals(CompletenessState.COMPLETE, dayStateRepository
                .findByWorkspaceIdAndTrafficSourceAccountIdAndReportDate(fx.workspace.getId(), fx.tsa.getId(), day)
                .orElseThrow().getState());

        DataQualityEvent quality = qualityEventRepository.saveAndFlush(DataQualityEvent.create(fx.workspace.getId(),
                "GOOGLE_ADS", fx.tsa.getId(), day, "TRAFFIC_SOURCE_ACCOUNT", fx.tsa.getId(), "STALE_FEED",
                QualitySeverity.WARN, "account has not pushed", Map.of("hours", 3), "STALE_FEED:" + fx.tsa.getId(),
                NOW));
        assertTrue(qualityEventRepository.existsByWorkspaceIdAndDedupeKey(
                fx.workspace.getId(), "STALE_FEED:" + fx.tsa.getId()));
        assertFalse(qualityEventRepository.existsByWorkspaceIdAndDedupeKey(
                other.workspace.getId(), "STALE_FEED:" + fx.tsa.getId()));
        assertNotNull(quality.getId());
    }

    @Test
    void shouldEnforceIdempotencyAndUniqueConstraints() {
        Fixture fx = fixture();
        WebhookEvent event = webhookEventRepository.saveAndFlush(WebhookEvent.create(
                fx.workspace.getId(), fx.account.getId(), WebhookSourceType.AFFILIATE_POSTBACK,
                "c".repeat(64), WebhookAuthResult.OK, WebhookProcessingStatus.PROCESSED,
                null, null, null, NOW));
        expectViolation(() -> webhookEventRepository.saveAndFlush(WebhookEvent.create(
                fx.workspace.getId(), fx.account.getId(), WebhookSourceType.AFFILIATE_POSTBACK,
                "c".repeat(64), WebhookAuthResult.OK, WebhookProcessingStatus.RECEIVED, null, null, null, NOW)));

        Conversion conversion = conversionRepository.saveAndFlush(Conversion.create(
                fx.workspace.getId(), fx.account.getId(), "DUP-1", null, ConversionStatus.PENDING,
                null, null, null, null, NOW, null, null, false, event.getId(), NOW));
        expectViolation(() -> conversionRepository.saveAndFlush(Conversion.create(
                fx.workspace.getId(), fx.account.getId(), "DUP-1", null, ConversionStatus.PENDING,
                null, null, null, null, NOW, null, null, false, event.getId(), NOW)));

        attributionRepository.saveAndFlush(AttributionRecord.create(
                fx.workspace.getId(), conversion.getId(), fx.account.getId(), "GOOGLE_ADS", "", "", "", "", null,
                null, null, null, null, AttributionLevel.NONE, AttributionStatus.UNMATCHED,
                AttributionMethod.PLATFORM_LAST_CLICK_SUBID, "platform", "v1", 1, true, "R3-01-v1",
                null, null, null, null, null, NOW));
        expectViolation(() -> attributionRepository.saveAndFlush(AttributionRecord.create(
                fx.workspace.getId(), conversion.getId(), fx.account.getId(), "GOOGLE_ADS", "", "", "", "", null,
                null, null, null, null, AttributionLevel.NONE, AttributionStatus.UNMATCHED,
                AttributionMethod.PLATFORM_LAST_CLICK_SUBID, "platform", "v1", 2, true, "R3-01-v1",
                null, null, null, null, null, NOW)));
        expectViolation(() -> attributionRepository.saveAndFlush(AttributionRecord.create(
                fx.workspace.getId(), conversion.getId(), fx.account.getId(), "GOOGLE_ADS", "", "", "", "", null,
                null, null, null, null, AttributionLevel.NONE, AttributionStatus.UNMATCHED,
                AttributionMethod.PLATFORM_LAST_CLICK_SUBID, "platform", "v1", 1, false, "R3-01-v1",
                null, null, null, null, null, NOW)));

        UUID batchId = UUID.randomUUID();
        GoogleAdsMetricBatch batch = GoogleAdsMetricBatch.create(fx.workspace.getId(), fx.tsa.getId(), batchId,
                1, 1, 0, 1, MetricBatchStatus.PROCESSED, MetricBatchKind.PUSH, null, null, null, null, NOW);
        batchRepository.saveAndFlush(batch);
        expectViolation(() -> batchRepository.saveAndFlush(GoogleAdsMetricBatch.create(fx.workspace.getId(),
                fx.tsa.getId(), batchId, 1, 1, 0, 1, MetricBatchStatus.PROCESSED, MetricBatchKind.PUSH,
                null, null, null, null, NOW)));

        metricRepository.saveAndFlush(GoogleAdsDailyMetric.create(fx.workspace.getId(), fx.tsa.getId(),
                "1234567890", "111", "", LocalDate.of(2026, 12, 29), 10L, 2L, new BigDecimal("1.000000"),
                "CNY", MetricSource.ADS_FRONT_PUSH, null, NOW));
        expectViolation(() -> metricRepository.saveAndFlush(GoogleAdsDailyMetric.create(fx.workspace.getId(),
                fx.tsa.getId(), "1234567890", "111", "", LocalDate.of(2026, 12, 29), 10L, 2L,
                new BigDecimal("1.000000"), "CNY", MetricSource.ADS_FRONT_PUSH, null, NOW)));

        fxRateRepository.saveAndFlush(FxRate.create("EUR", "CNY", new BigDecimal("7.80000000"),
                LocalDate.of(2026, 12, 29), 1, NOW, FxSource.MANUAL, null, NOW));
        expectViolation(() -> fxRateRepository.saveAndFlush(FxRate.create("EUR", "CNY",
                new BigDecimal("7.90000000"), LocalDate.of(2026, 12, 29), 1, NOW, FxSource.MANUAL, null, NOW)));

        syncStateRepository.saveAndFlush(DataSyncState.create(fx.workspace.getId(), "GOOGLE_ADS", fx.tsa.getId(),
                null, null, NOW));
        expectViolation(() -> syncStateRepository.saveAndFlush(DataSyncState.create(fx.workspace.getId(),
                "GOOGLE_ADS", fx.tsa.getId(), null, null, NOW)));

        dayStateRepository.saveAndFlush(MetricDayState.create(fx.workspace.getId(), "GOOGLE_ADS", fx.tsa.getId(),
                LocalDate.of(2026, 12, 29), NOW.plusSeconds(3600), NOW));
        expectViolation(() -> dayStateRepository.saveAndFlush(MetricDayState.create(fx.workspace.getId(),
                "GOOGLE_ADS", fx.tsa.getId(), LocalDate.of(2026, 12, 29), NOW.plusSeconds(3600), NOW)));

        qualityEventRepository.saveAndFlush(DataQualityEvent.create(fx.workspace.getId(), "GOOGLE_ADS",
                fx.tsa.getId(), null, null, null, "STALE_FEED", QualitySeverity.WARN, null, null, "dedupe-1", NOW));
        expectViolation(() -> qualityEventRepository.saveAndFlush(DataQualityEvent.create(fx.workspace.getId(),
                "GOOGLE_ADS", fx.tsa.getId(), null, null, null, "STALE_FEED", QualitySeverity.WARN, null, null,
                "dedupe-1", NOW)));
        // nullable dedupe keys never collide
        qualityEventRepository.saveAndFlush(DataQualityEvent.create(fx.workspace.getId(), "GOOGLE_ADS",
                fx.tsa.getId(), null, null, null, "LATE_PUSH", QualitySeverity.INFO, null, null, null, NOW));
        qualityEventRepository.saveAndFlush(DataQualityEvent.create(fx.workspace.getId(), "GOOGLE_ADS",
                fx.tsa.getId(), null, null, null, "LATE_PUSH", QualitySeverity.INFO, null, null, null, NOW));
    }

    @Test
    void shouldEnforceTenantCompositeForeignKeysAndCheckConstraints() {
        Fixture fx = fixture();
        Fixture other = fixture();
        WebhookEvent event = webhookEventRepository.saveAndFlush(WebhookEvent.create(
                fx.workspace.getId(), fx.account.getId(), WebhookSourceType.AFFILIATE_POSTBACK, "e".repeat(64),
                WebhookAuthResult.OK, WebhookProcessingStatus.PROCESSED, null, null, null, NOW));
        Conversion conversion = conversionRepository.saveAndFlush(Conversion.create(
                fx.workspace.getId(), fx.account.getId(), "E1", null, ConversionStatus.PENDING, null, null,
                null, null, NOW, null, null, false, event.getId(), NOW));

        // cross-workspace composite FK negatives
        expectViolation(() -> jdbcTemplate.update(
                "INSERT INTO webhook_events (workspace_id, network_account_id, event_fingerprint, processing_status) "
                        + "VALUES (?, ?, ?, 'RECEIVED')", other.workspace.getId(), fx.account.getId(), "f".repeat(64)));
        expectViolation(() -> jdbcTemplate.update(
                "INSERT INTO conversions (workspace_id, network_account_id, external_conversion_id, status) "
                        + "VALUES (?, ?, 'CROSS', 'PENDING')", other.workspace.getId(), fx.account.getId()));
        expectViolation(() -> jdbcTemplate.update(
                "INSERT INTO attribution_records (workspace_id, conversion_id, network_account_id, rule_version) "
                        + "VALUES (?, ?, ?, 'v1')", fx.workspace.getId(), conversion.getId(), other.account.getId()));
        expectViolation(() -> jdbcTemplate.update(
                "INSERT INTO google_ads_daily_metrics (workspace_id, google_ads_customer_id, "
                        + "traffic_source_account_id, google_ads_campaign_id, report_date, currency) "
                        + "VALUES (?, '1234567890', ?, '111', DATE '2026-12-29', 'CNY')",
                other.workspace.getId(), fx.tsa.getId()));
        expectViolation(() -> jdbcTemplate.update(
                "INSERT INTO conversion_status_history (workspace_id, conversion_id, to_status) VALUES (?, ?, 'APPROVED')",
                other.workspace.getId(), conversion.getId()));
        expectViolation(() -> jdbcTemplate.update(
                "INSERT INTO data_sync_state (workspace_id, traffic_source, traffic_source_account_id) "
                        + "VALUES (?, 'GOOGLE_ADS', ?)", other.workspace.getId(), fx.tsa.getId()));
        expectViolation(() -> jdbcTemplate.update(
                "INSERT INTO metric_day_state (workspace_id, traffic_source, traffic_source_account_id, report_date, "
                        + "cutoff_at, state) VALUES (?, 'GOOGLE_ADS', ?, DATE '2026-12-29', now(), 'UNKNOWN')",
                other.workspace.getId(), fx.tsa.getId()));
        expectViolation(() -> jdbcTemplate.update(
                "INSERT INTO reconciliation_records (workspace_id, google_ads_customer_id, traffic_source_account_id, "
                        + "google_ads_campaign_id, report_date, cost_currency, status, data_state, as_of) "
                        + "VALUES (?, '1234567890', ?, '111', DATE '2026-12-29', 'CNY', 'PROVISIONAL', 'PROVISIONAL', now())",
                other.workspace.getId(), fx.tsa.getId()));
        expectViolation(() -> jdbcTemplate.update(
                "INSERT INTO data_quality_events (workspace_id, traffic_source, traffic_source_account_id, code, severity) "
                        + "VALUES (?, 'GOOGLE_ADS', ?, 'STALE_FEED', 'WARN')", other.workspace.getId(), fx.tsa.getId()));

        // internal_ad_id composite FK (P1-1)
        Ad adA = adRow(fx);
        Conversion otherConversion = conversionRepository.saveAndFlush(Conversion.create(
                other.workspace.getId(), other.account.getId(), "E2", null, ConversionStatus.PENDING, null, null,
                null, null, NOW, null, null, false, null, NOW));
        expectViolation(() -> jdbcTemplate.update(
                "INSERT INTO attribution_records (workspace_id, conversion_id, network_account_id, internal_ad_id, "
                        + "rule_version) VALUES (?, ?, ?, ?, 'v1')",
                other.workspace.getId(), otherConversion.getId(), other.account.getId(), adA.getId()));
        // valid internal ad in the same workspace is accepted
        jdbcTemplate.update(
                "INSERT INTO attribution_records (workspace_id, conversion_id, network_account_id, internal_ad_id, "
                        + "rule_version) VALUES (?, ?, ?, ?, 'v1')",
                fx.workspace.getId(), conversion.getId(), fx.account.getId(), adA.getId());

        // data_sync_state.last_push_batch_id composite FK (batch belongs to another workspace)
        UUID otherBatchId = UUID.randomUUID();
        batchRepository.saveAndFlush(GoogleAdsMetricBatch.create(other.workspace.getId(), other.tsa.getId(),
                otherBatchId, 0, 0, 0, 0, MetricBatchStatus.PROCESSED, MetricBatchKind.PUSH, null, null, null, null, NOW));
        expectViolation(() -> jdbcTemplate.update(
                "INSERT INTO data_sync_state (workspace_id, traffic_source, traffic_source_account_id, last_push_batch_id) "
                        + "VALUES (?, 'GOOGLE_ADS', ?, ?)", fx.workspace.getId(), fx.tsa.getId(), otherBatchId));

        // CHECK negatives
        expectViolation(() -> jdbcTemplate.update(
                "INSERT INTO conversions (workspace_id, network_account_id, external_conversion_id, status) "
                        + "VALUES (?, ?, 'BOGUS', 'BOGUS')", fx.workspace.getId(), fx.account.getId()));
        expectViolation(() -> jdbcTemplate.update(
                "INSERT INTO conversions (workspace_id, network_account_id, external_conversion_id, status, "
                        + "external_account_id) VALUES (?, ?, 'BAD-ACCT', 'PENDING', 'abc')",
                fx.workspace.getId(), fx.account.getId()));
        expectViolation(() -> jdbcTemplate.update(
                "INSERT INTO conversions (workspace_id, network_account_id, external_conversion_id, status, "
                        + "attribution_window) VALUES (?, ?, 'BAD-WIN', 'PENDING', 'BAD WINDOW')",
                fx.workspace.getId(), fx.account.getId()));
        expectViolation(() -> jdbcTemplate.update(
                "INSERT INTO webhook_events (workspace_id, network_account_id, event_fingerprint, processing_status, "
                        + "auth_result, raw_payload) VALUES (?, ?, ?, 'FAILED', 'BAD_TOKEN', '{}'::jsonb)",
                fx.workspace.getId(), fx.account.getId(), "9".repeat(64)));
        expectViolation(() -> jdbcTemplate.update(
                "INSERT INTO data_quality_events (workspace_id, traffic_source, code, severity, details) "
                        + "VALUES (?, 'GOOGLE_ADS', 'X', 'WARN', '[]'::jsonb)", fx.workspace.getId()));
        expectViolation(() -> jdbcTemplate.update(
                "INSERT INTO attribution_records (workspace_id, conversion_id, network_account_id, rule_version, "
                        + "attribution_level) VALUES (?, ?, ?, 'v1', 'GCLID')",
                fx.workspace.getId(), conversion.getId(), fx.account.getId()));
        expectViolation(() -> jdbcTemplate.update(
                "INSERT INTO google_ads_daily_metrics (workspace_id, google_ads_customer_id, google_ads_campaign_id, "
                        + "report_date, currency, clicks) VALUES (?, '1234567890', '999', DATE '2026-12-29', 'CNY', -1)",
                fx.workspace.getId()));
        expectViolation(() -> jdbcTemplate.update(
                "INSERT INTO fx_rates (base_currency, quote_currency, rate, effective_from, version, fetched_at, source) "
                        + "VALUES ('USD', 'CNY', 0, DATE '2026-12-29', 99, now(), 'MANUAL')"));
        expectViolation(() -> jdbcTemplate.update(
                "INSERT INTO fx_rates (base_currency, quote_currency, rate, effective_from, version, fetched_at, source) "
                        + "VALUES ('USD', 'USD', 1, DATE '2026-12-29', 98, now(), 'MANUAL')"));
        expectViolation(() -> jdbcTemplate.update(
                "INSERT INTO data_quality_events (workspace_id, traffic_source, code, severity) "
                        + "VALUES (?, 'GOOGLE_ADS', 'X', 'FATAL')", fx.workspace.getId()));
        expectViolation(() -> jdbcTemplate.update(
                "INSERT INTO data_sync_state (workspace_id, traffic_source, traffic_source_account_id, status) "
                        + "VALUES (?, 'GOOGLE_ADS', ?, 'BOGUS')", fx.workspace.getId(), fx.tsa.getId()));
        expectViolation(() -> jdbcTemplate.update(
                "INSERT INTO webhook_events (workspace_id, network_account_id, event_fingerprint, processing_status) "
                        + "VALUES (?, ?, 'NOTHEX', 'RECEIVED')", fx.workspace.getId(), fx.account.getId()));
        // valid inserts still work
        jdbcTemplate.update(
                "INSERT INTO conversions (workspace_id, network_account_id, external_conversion_id, status) "
                        + "VALUES (?, ?, 'OK-1', 'PENDING')", fx.workspace.getId(), fx.account.getId());
    }

    @Test
    void shouldSeedTrackingPermissionsForOwnerAndAdminOnly() {
        assertEquals(2, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM permissions WHERE code IN ('tracking:read', 'tracking:manage')", Integer.class));
        for (String role : List.of("OWNER", "ADMIN")) {
            assertEquals(2, jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM role_permissions rp JOIN roles r ON r.id = rp.role_id "
                            + "JOIN permissions p ON p.id = rp.permission_id "
                            + "WHERE r.code = ? AND p.code IN ('tracking:read', 'tracking:manage')",
                    Integer.class, role));
        }
        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM role_permissions rp JOIN roles r ON r.id = rp.role_id "
                        + "JOIN permissions p ON p.id = rp.permission_id "
                        + "WHERE r.code = 'MEMBER' AND p.code IN ('tracking:read', 'tracking:manage')",
                Integer.class));
    }

    private record Fixture(Workspace workspace, NetworkAccount account, TrafficSourceAccount tsa) {
    }

    private Fixture fixture() {
        Workspace workspace = workspaceRepository.saveAndFlush(
                new Workspace("Tracking", "trk-" + UUID.randomUUID()));
        UUID networkId = networkRepository.findByCode("bonusarrive").orElseThrow().getId();
        NetworkAccount account = networkAccountRepository.saveAndFlush(NetworkAccount.create(
                workspace.getId(), networkId, "Network account " + UUID.randomUUID(),
                "publisher-" + UUID.randomUUID().toString().substring(0, 8), "bonusarrive", "v1", null));
        String sourceCode = trafficSourceRepository.findByCode("GOOGLE_ADS").orElseThrow().getCode();
        TrafficSourceAccount tsa = trafficSourceAccountRepository.saveAndFlush(TrafficSourceAccount.create(
                workspace.getId(), sourceCode, "1234" + (100000 + Math.abs(workspace.getId().hashCode()) % 900000),
                "Main account", "USD", "Asia/Shanghai", null, null));
        return new Fixture(workspace, account, tsa);
    }

    private Ad adRow(Fixture fx) {
        UUID networkId = networkRepository.findByCode("bonusarrive").orElseThrow().getId();
        NetworkAccount account = networkAccountRepository.findByIdAndWorkspaceId(fx.account.getId(), fx.workspace.getId())
                .orElseThrow();
        Program program = programRepository.saveAndFlush(Program.create(
                fx.workspace.getId(), account.getId(), null, "Program " + UUID.randomUUID(), null, null, null, null, null));
        Offer offer = offerRepository.saveAndFlush(Offer.create(
                fx.workspace.getId(), program.getId(), null, "Tracking offer", null,
                "https://brand.example/landing", "https://www.bonusarrive.com/link?ad=1&c=2&url=",
                null, List.of("US"), null, "USD", null, null, null));
        UUID trafficSourceId = trafficSourceRepository.findByCode("GOOGLE_ADS").orElseThrow().getId();
        Campaign campaign = campaignRepository.saveAndFlush(Campaign.create(
                fx.workspace.getId(), trafficSourceId, offer.getId(), "Tracking campaign",
                "trk-" + UUID.randomUUID().toString().substring(0, 8), null, "US", null, null, null,
                TargetType.NONE, null, null, null, null, null, null));
        AdGroup group = adGroupRepository.saveAndFlush(
                AdGroup.create(fx.workspace.getId(), campaign.getId(), "Main"));
        return adRepository.saveAndFlush(Ad.create(fx.workspace.getId(), campaign.getId(), group.getId(), "Ad", null));
    }

    private static void expectViolation(Runnable action) {
        assertThrows(DataIntegrityViolationException.class, action::run);
    }
}
