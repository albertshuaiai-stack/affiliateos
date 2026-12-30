package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.tracking.domain.ReconciliationRecord;
import com.affiliateos.backend.tracking.domain.ReconciliationRun;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Read views for webhook token management, freshness and reconciliation APIs. */
public final class TrackingViews {

    private TrackingViews() {
    }

    public record WebhookTokenView(
            UUID accountId,
            String networkCode,
            String token,
            int tokenVersion,
            String webhookPath
    ) {
    }

    public record FreshnessScanResult(
            int scanned,
            int fresh,
            int stale,
            int disconnected,
            int unknown
    ) {
    }

    public record ReconciliationRunView(
            UUID runId,
            LocalDate windowFrom,
            LocalDate windowTo,
            Instant asOf,
            String trigger,
            String status,
            int cellCount,
            int flaggedCount
    ) {
        public static ReconciliationRunView from(ReconciliationRun run) {
            return new ReconciliationRunView(
                    run.getId(), run.getWindowFrom(), run.getWindowTo(), run.getAsOf(), run.getTrigger().name(),
                    run.getStatus().name(), run.getCellCount(), run.getFlaggedCount());
        }
    }

    public record ReconciliationRecordView(
            LocalDate reportDate,
            String externalAccountId,
            String externalCampaignId,
            String externalAdGroupId,
            UUID campaignId,
            UUID adGroupId,
            UUID offerId,
            String costCurrency,
            Long clicks,
            Long impressions,
            BigDecimal costAmount,
            int conversionsPending,
            int conversionsApproved,
            int conversionsRejected,
            int conversionsReversed,
            BigDecimal commissionPending,
            BigDecimal commissionApproved,
            BigDecimal commissionRejected,
            BigDecimal commissionReversed,
            String commissionCurrency,
            BigDecimal commissionApprovedNormalized,
            BigDecimal fxRate,
            String fxSource,
            LocalDate fxEffectiveDate,
            Integer fxVersion,
            BigDecimal roas,
            BigDecimal epc,
            BigDecimal cpa,
            BigDecimal conversionRate,
            String status,
            String dataState,
            String attributionModelVersion,
            String metricFormulaVersion,
            List<String> flags,
            List<String> qualityFlags,
            Instant asOf,
            Instant freshnessAt,
            String completeness,
            String groupBy
    ) {
        public static ReconciliationRecordView from(ReconciliationRecord r) {
            return new ReconciliationRecordView(
                    r.getReportDate(), r.getGoogleAdsCustomerId(), r.getGoogleAdsCampaignId(),
                    r.getGoogleAdsAdgroupId(), r.getCampaignId(), r.getAdgroupId(), r.getOfferId(),
                    r.getCostCurrency(), r.getClicks(), r.getImpressions(), r.getCostAmount(),
                    r.getConversionsPending(), r.getConversionsApproved(), r.getConversionsRejected(),
                    r.getConversionsReversed(), r.getCommissionPending(), r.getCommissionApproved(),
                    r.getCommissionRejected(), r.getCommissionReversed(), r.getCommissionCurrency(),
                    r.getCommissionApprovedNormalized(), r.getFxRate(), r.getFxSource(), r.getFxEffectiveDate(),
                    r.getFxVersion(), r.getRoas(), r.getEpc(), r.getCpa(), r.getConversionRate(),
                    r.getStatus().name(), r.getDataState().name(), r.getAttributionModelVersion(),
                    r.getMetricFormulaVersion(), r.getFlags(), r.getQualityFlags(), r.getAsOf(),
                    r.getFreshnessAt(), r.getCompleteness() == null ? null : r.getCompleteness().name(), null);
        }
    }
}
