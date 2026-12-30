package com.affiliateos.backend.tracking.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TrackingDomainTests {

    private static final UUID WS = UUID.randomUUID();
    private static final UUID ACCOUNT = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-12-30T02:00:00Z");

    @Test
    void conversionStatusTransitionsFollowStateMachine() {
        assertTrue(ConversionStatus.PENDING.canTransitionTo(ConversionStatus.APPROVED));
        assertTrue(ConversionStatus.PENDING.canTransitionTo(ConversionStatus.REJECTED));
        assertTrue(ConversionStatus.PENDING.canTransitionTo(ConversionStatus.REVERSED));
        assertTrue(ConversionStatus.APPROVED.canTransitionTo(ConversionStatus.REVERSED));
        assertFalse(ConversionStatus.APPROVED.canTransitionTo(ConversionStatus.PENDING));
        assertFalse(ConversionStatus.APPROVED.canTransitionTo(ConversionStatus.REJECTED));
        assertFalse(ConversionStatus.REJECTED.canTransitionTo(ConversionStatus.APPROVED));
        assertFalse(ConversionStatus.REVERSED.canTransitionTo(ConversionStatus.APPROVED));
        assertTrue(ConversionStatus.REJECTED.isTerminal());
        assertTrue(ConversionStatus.REVERSED.isTerminal());
        assertFalse(ConversionStatus.PENDING.isTerminal());

        Conversion conversion = Conversion.create(WS, ACCOUNT, "B123", null, ConversionStatus.PENDING,
                new BigDecimal("120.00"), "USD", new BigDecimal("9.60"), "USD", NOW, "111_1234567890",
                "222_Cj0KCQ", false, null, NOW);
        assertFalse(conversion.changeStatus(ConversionStatus.PENDING, NOW));
        assertTrue(conversion.changeStatus(ConversionStatus.APPROVED, NOW.plusSeconds(60)));
        assertEquals(ConversionStatus.APPROVED, conversion.getStatus());
        // illegal transition: state unchanged, no exception
        assertFalse(conversion.changeStatus(ConversionStatus.REJECTED, NOW.plusSeconds(120)));
        assertEquals(ConversionStatus.APPROVED, conversion.getStatus());
        assertTrue(conversion.changeStatus(ConversionStatus.REVERSED, NOW.plusSeconds(180)));
        assertEquals(ConversionStatus.REVERSED, conversion.getStatus());
    }

    @Test
    void conversionCreateValidatesFieldsAndAppliesAttribution() {
        assertThrows(IllegalArgumentException.class, () -> Conversion.create(WS, ACCOUNT, " ", null,
                ConversionStatus.PENDING, null, null, null, null, null, null, null, false, null, NOW));
        assertThrows(IllegalArgumentException.class, () -> Conversion.create(WS, ACCOUNT, "X", null,
                ConversionStatus.PENDING, new BigDecimal("-1"), "USD", null, null, null, null, null, false, null, NOW));
        assertThrows(IllegalArgumentException.class, () -> Conversion.create(WS, ACCOUNT, "X", null,
                ConversionStatus.PENDING, null, "US", null, null, null, null, null, false, null, NOW));

        Conversion conversion = Conversion.create(WS, ACCOUNT, "B123", "ORDER-1", ConversionStatus.PENDING,
                new BigDecimal("120.00"), "usd", new BigDecimal("9.60"), "usd", NOW, "111_1234567890",
                "222_Cj0KCQ", false, null, NOW);
        assertEquals("USD", conversion.getAmountCurrency());
        assertEquals("USD", conversion.getCommissionCurrency());
        assertEquals("GOOGLE_ADS", conversion.getTrafficSource());
        assertEquals(AttributionLevel.NONE, conversion.getAttributionLevel());
        assertEquals(MatchStatus.UNMATCHED, conversion.getMatchStatus());

        UUID campaignId = UUID.randomUUID();
        UUID adGroupId = UUID.randomUUID();
        UUID offerId = UUID.randomUUID();
        conversion.applyAttribution("GOOGLE_ADS", "1234567890", "111", "222", "", "Cj0KCQ",
                campaignId, adGroupId, offerId, MatchStatus.MATCHED, AttributionLevel.CLICK, 2, "v1",
                LocalDate.of(2026, 12, 29), NOW.plusSeconds(30));
        assertEquals("1234567890", conversion.getExternalAccountId());
        assertEquals("1234567890", conversion.getGoogleAdsCustomerId());
        assertEquals("111", conversion.getGoogleAdsCampaignId());
        assertEquals("Cj0KCQ", conversion.getGclid());
        assertEquals(campaignId, conversion.getCampaignId());
        assertEquals(AttributionLevel.CLICK, conversion.getAttributionLevel());
        assertEquals(MatchStatus.MATCHED, conversion.getMatchStatus());
        assertEquals(2, conversion.getAttributionVersion());
        assertEquals(LocalDate.of(2026, 12, 29), conversion.getCampaignLocalDate());

        // google_ads_* aliases are only mirrored for GOOGLE_ADS (not for other traffic sources)
        Conversion meta = Conversion.create(WS, ACCOUNT, "M-1", null, ConversionStatus.PENDING,
                null, null, null, null, NOW, null, null, false, null, NOW);
        meta.applyAttribution("META", "acct-meta", "cmp-1", "adg-1", "ad-1", "click-1",
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), MatchStatus.MATCHED,
                AttributionLevel.AD, 2, "v1", LocalDate.of(2026, 12, 30), NOW);
        assertEquals("META", meta.getTrafficSource());
        assertEquals("acct-meta", meta.getExternalAccountId());
        assertEquals("click-1", meta.getExternalClickId());
        assertNull(meta.getGoogleAdsCustomerId());
        assertNull(meta.getGoogleAdsCampaignId());
        assertNull(meta.getGoogleAdsAdgroupId());
        assertNull(meta.getGclid());
    }

    @Test
    void webhookEventAuthFailureNeverStoresPayload() {
        WebhookEvent failure = WebhookEvent.create(WS, ACCOUNT, WebhookSourceType.AFFILIATE_POSTBACK,
                "a".repeat(64), WebhookAuthResult.BAD_TOKEN, WebhookProcessingStatus.RECEIVED,
                "application/json", "203.0.113.7", Map.of("orderId", "B123"), NOW);
        assertNull(failure.getRawPayload());
        assertEquals("BAD_TOKEN", failure.getErrorCode());
        assertTrue(failure.getProcessingStatus().isTerminal() == false);
        failure.markProcessed(WebhookProcessingStatus.FAILED, "BAD_TOKEN", NOW.plusSeconds(1));
        assertTrue(failure.getProcessingStatus().isTerminal());
        assertThrows(IllegalStateException.class,
                () -> failure.markProcessed(WebhookProcessingStatus.DUPLICATE, null, NOW.plusSeconds(2)));

        assertThrows(IllegalArgumentException.class, () -> WebhookEvent.create(WS, ACCOUNT,
                WebhookSourceType.AFFILIATE_POSTBACK, "not-a-hash", WebhookAuthResult.OK,
                WebhookProcessingStatus.RECEIVED, null, null, Map.of(), NOW));
        WebhookEvent ok = WebhookEvent.create(WS, ACCOUNT, WebhookSourceType.AFFILIATE_POSTBACK,
                "b".repeat(64), WebhookAuthResult.OK, WebhookProcessingStatus.RECEIVED,
                "application/json", null, Map.of("orderId", "B123"), NOW);
        assertEquals("B123", ok.getRawPayload().get("orderId"));
    }

    @Test
    void webhookTokenLifecycleRotatesAndRevokes() {
        String h1 = "1".repeat(64);
        String h2 = "2".repeat(64);
        NetworkAccountWebhook webhook = NetworkAccountWebhook.create(WS, ACCOUNT, h1, null, NOW);
        assertEquals(1, webhook.getTokenVersion());
        assertEquals(WebhookTokenStatus.ACTIVE, webhook.getStatus());
        webhook.rotateToken(h2, NOW.plusSeconds(10));
        assertEquals(h2, webhook.getTokenHash());
        assertEquals(2, webhook.getTokenVersion());
        webhook.revoke(NOW.plusSeconds(20));
        assertEquals(WebhookTokenStatus.REVOKED, webhook.getStatus());
        // revocation keeps the hash (audit trail; status is the gate)
        assertEquals(h2, webhook.getTokenHash());
        assertThrows(IllegalStateException.class, () -> webhook.rotateToken(h1, NOW.plusSeconds(30)));
        webhook.revoke(NOW.plusSeconds(40));
        assertEquals(WebhookTokenStatus.REVOKED, webhook.getStatus());
        assertThrows(IllegalArgumentException.class,
                () -> NetworkAccountWebhook.create(WS, ACCOUNT, "XYZ", null, NOW));
    }

    @Test
    void attributionRowDeactivatesOnlyCurrentFlag() {
        AttributionRecord record = AttributionRecord.create(WS, UUID.randomUUID(), ACCOUNT,
                "GOOGLE_ADS", "", "", "", "", null, null, null, null, null,
                AttributionLevel.NONE, AttributionStatus.UNMATCHED, AttributionMethod.PLATFORM_LAST_CLICK_SUBID,
                "platform", "v1", 1, true, "R3-01-v1", null, null, null, null, null, NOW);
        assertEquals("", record.getExternalAccountId());
        assertTrue(record.isCurrent());
        record.deactivate(NOW.plusSeconds(5));
        assertFalse(record.isCurrent());
        record.deactivate(NOW.plusSeconds(10));
        assertFalse(record.isCurrent());
        assertThrows(IllegalArgumentException.class, () -> AttributionRecord.create(WS, UUID.randomUUID(),
                ACCOUNT, "GOOGLE_ADS", "", "", "", "", null, null, null, null, null,
                AttributionLevel.NONE, AttributionStatus.UNMATCHED, AttributionMethod.PLATFORM_LAST_CLICK_SUBID,
                "platform", "v1", 0, true, "R3-01-v1", null, null, null, null, null, NOW));
    }

    @Test
    void metricDayStateNeverCompletesBeforeCutoffOrFromOneRow() {
        LocalDate day = LocalDate.of(2026, 12, 29);
        Instant cutoff = Instant.parse("2026-12-30T06:00:00Z");
        MetricDayState state = MetricDayState.create(WS, "GOOGLE_ADS", ACCOUNT, day, cutoff, NOW);
        state.recompute(2, 1, List.of(Map.of("campaignId", "111", "adGroupId", "222")), cutoff, cutoff.minusSeconds(3600));
        assertEquals(CompletenessState.PROVISIONAL, state.getState());
        assertEquals(new BigDecimal("0.500000"), state.getCoverageRatio());
        assertEquals(1, state.getMissingRows());
        state.recompute(2, 2, List.of(), cutoff, cutoff.plusSeconds(60));
        assertEquals(CompletenessState.COMPLETE, state.getState());
        assertEquals(0, state.getMissingRows());
        state.recompute(2, 1, List.of(Map.of("campaignId", "111")), cutoff, cutoff.plusSeconds(120));
        assertEquals(CompletenessState.PARTIAL, state.getState());
        state.recompute(0, 0, List.of(), cutoff, cutoff.plusSeconds(180));
        assertEquals(CompletenessState.UNKNOWN, state.getState());
        assertNull(state.getCoverageRatio());
        assertNull(state.getMissingKeys());
        // expected=0 stays UNKNOWN even when rows were received (never PARTIAL)
        state.recompute(0, 1, List.of(Map.of("campaignId", "111")), cutoff, cutoff.plusSeconds(200));
        assertEquals(CompletenessState.UNKNOWN, state.getState());
        assertNull(state.getCoverageRatio());
        assertNull(state.getMissingKeys());
        assertThrows(IllegalArgumentException.class, () -> state.recompute(-1, 0, List.of(), cutoff, NOW));
    }

    @Test
    void dataSyncStateAndReconciliationRunLifecycle() {
        DataSyncState sync = DataSyncState.create(WS, "GOOGLE_ADS", ACCOUNT, 1800, 3600, NOW);
        assertEquals(SyncStatus.UNKNOWN, sync.getStatus());
        sync.recordSuccess(UUID.randomUUID(), LocalDate.of(2026, 12, 29), NOW.plusSeconds(10));
        assertEquals(0, sync.getConsecutiveFailures());
        assertEquals(LocalDate.of(2026, 12, 29), sync.getLastReportDate());
        sync.changeStatus(SyncStatus.FRESH, NOW.plusSeconds(10));
        sync.recordFailure("PROVIDER_ERROR", NOW.plusSeconds(20));
        sync.recordFailure("PROVIDER_ERROR", NOW.plusSeconds(30));
        assertEquals(2, sync.getConsecutiveFailures());
        assertEquals("PROVIDER_ERROR", sync.getLastErrorCategory());
        assertThrows(IllegalArgumentException.class,
                () -> DataSyncState.create(WS, "GOOGLE_ADS", ACCOUNT, 0, null, NOW));

        ReconciliationRun run = ReconciliationRun.start(WS, LocalDate.of(2026, 12, 29), LocalDate.of(2026, 12, 29),
                NOW, ReconciliationTrigger.MANUAL, NOW);
        run.complete(3, 1, NOW.plusSeconds(5));
        assertEquals(ReconciliationRunStatus.SUCCEEDED, run.getStatus());
        assertEquals(3, run.getCellCount());
        assertThrows(IllegalStateException.class, () -> run.complete(1, 0, NOW.plusSeconds(6)));
        assertThrows(IllegalArgumentException.class, () -> ReconciliationRun.start(WS,
                LocalDate.of(2026, 12, 30), LocalDate.of(2026, 12, 29), NOW, ReconciliationTrigger.MANUAL, NOW));
        ReconciliationRun failed = ReconciliationRun.start(WS, LocalDate.of(2026, 12, 29), LocalDate.of(2026, 12, 29),
                NOW, ReconciliationTrigger.EVENT, NOW);
        failed.fail("boom", NOW.plusSeconds(5));
        assertEquals(ReconciliationRunStatus.FAILED, failed.getStatus());
    }

    @Test
    void fxRateAndDataQualityEventValidate() {
        FxRate rate = FxRate.create("usd", "cny", new BigDecimal("7.1"), LocalDate.of(2026, 12, 29), 1, NOW,
                FxSource.MANUAL, null, NOW);
        assertEquals("USD", rate.getBaseCurrency());
        assertEquals("CNY", rate.getQuoteCurrency());
        assertThrows(IllegalArgumentException.class, () -> FxRate.create("USD", "USD", new BigDecimal("1"),
                LocalDate.of(2026, 12, 29), 1, NOW, FxSource.MANUAL, null, NOW));
        assertThrows(IllegalArgumentException.class, () -> FxRate.create("USD", "CNY", BigDecimal.ZERO,
                LocalDate.of(2026, 12, 29), 1, NOW, FxSource.MANUAL, null, NOW));
        assertThrows(IllegalArgumentException.class, () -> FxRate.create("USD", "CNY", new BigDecimal("7.1"),
                LocalDate.of(2026, 12, 29), 0, NOW, FxSource.MANUAL, null, NOW));

        DataQualityEvent event = DataQualityEvent.create(WS, "GOOGLE_ADS", ACCOUNT, LocalDate.of(2026, 12, 29),
                "TRAFFIC_SOURCE_ACCOUNT", ACCOUNT, "STALE_FEED", QualitySeverity.WARN, "stale",
                Map.of("hours", 3), "STALE_FEED:acc:2026-12-29", NOW);
        assertNull(event.getResolvedAt());
        event.resolve(UUID.randomUUID(), NOW.plusSeconds(10));
        assertNotNull(event.getResolvedAt());
        UUID resolver = event.getResolvedBy();
        event.resolve(UUID.randomUUID(), NOW.plusSeconds(20));
        assertEquals(resolver, event.getResolvedBy());
        assertThrows(IllegalArgumentException.class, () -> DataQualityEvent.create(WS, "GOOGLE_ADS", ACCOUNT, null,
                null, null, " ", QualitySeverity.WARN, null, null, null, NOW));
    }
}
