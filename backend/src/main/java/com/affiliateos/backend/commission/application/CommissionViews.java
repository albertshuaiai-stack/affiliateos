package com.affiliateos.backend.commission.application;

import com.affiliateos.backend.commission.domain.CommissionAdjustment;
import com.affiliateos.backend.commission.domain.CommissionCurrentState;
import com.affiliateos.backend.commission.domain.CommissionEstimate;
import com.affiliateos.backend.commission.domain.CommissionPlatformObservation;
import com.affiliateos.backend.commission.domain.CommissionReconciliationRecord;
import com.affiliateos.backend.commission.domain.CommissionTransaction;
import com.affiliateos.backend.commission.domain.PayoutRecord;
import com.affiliateos.backend.commission.domain.Settlement;
import com.affiliateos.backend.commission.domain.SettlementItem;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Application-layer read views for 4.7 (money as strings, ISO dates/instants). */
public final class CommissionViews {

    private CommissionViews() {
    }

    /** Money string: plain, trailing zeros trimmed but at least 2 decimals ("9.60"). */
    public static String money(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal trimmed = value.stripTrailingZeros();
        if (trimmed.scale() < 2) {
            trimmed = trimmed.setScale(2);
        }
        return trimmed.toPlainString();
    }

    public record TransactionSummary(UUID id, UUID workspaceId, UUID conversionId, UUID offerId, UUID campaignId,
                                     UUID networkAccountId, String entryType, int entrySeq, String status, String origin,
                                     String amount, String currency, LocalDate metricDate, Instant occurredAt,
                                     String reasonCode, UUID targetEntryId, UUID adjustmentId,
                                     UUID platformObservationId, UUID settlementId) {
        public static TransactionSummary from(CommissionTransaction t) {
            return new TransactionSummary(t.getId(), t.getWorkspaceId(), t.getConversionId(), t.getOfferId(),
                    t.getCampaignId(), t.getNetworkAccountId(), t.getEntryType().name(), t.getEntrySeq(),
                    t.getStatus().name(), t.getOrigin().name(), money(t.getAmount()), t.getCurrency(),
                    t.getMetricDate(), t.getOccurredAt(), t.getReasonCode(), t.getTargetEntryId(),
                    t.getAdjustmentId(), t.getPlatformObservationId(), null);
        }
    }

    public record TransactionDetail(UUID id, UUID workspaceId, UUID conversionId, UUID offerId, UUID campaignId,
                                    UUID networkAccountId, String entryType, int entrySeq, String status, String origin,
                                    String amount, String currency, String baseAmount, String baseCurrency,
                                    LocalDate metricDate, Instant occurredAt, UUID platformObservationId,
                                    UUID targetEntryId, UUID adjustmentId, String ruleType, String ruleVersion,
                                    String ruleSnapshotHash, String engineVersion, String reasonCode, String reason,
                                    UUID createdBy, String idempotencyKey, Instant effectiveAt, Instant recordedAt,
                                    Instant createdAt, Map<String, Object> ruleSnapshot,
                                    Map<String, Object> calculationSnapshot) {
        public static TransactionDetail from(CommissionTransaction t) {
            return new TransactionDetail(t.getId(), t.getWorkspaceId(), t.getConversionId(), t.getOfferId(),
                    t.getCampaignId(), t.getNetworkAccountId(), t.getEntryType().name(), t.getEntrySeq(),
                    t.getStatus().name(), t.getOrigin().name(), money(t.getAmount()), t.getCurrency(),
                    money(t.getBaseAmount()), t.getBaseCurrency(), t.getMetricDate(), t.getOccurredAt(),
                    t.getPlatformObservationId(), t.getTargetEntryId(), t.getAdjustmentId(), t.getRuleType(),
                    t.getRuleVersion(), t.getRuleSnapshotHash(), t.getEngineVersion(), t.getReasonCode(),
                    t.getReason(), t.getCreatedBy(), t.getIdempotencyKey(), t.getEffectiveAt(), t.getRecordedAt(),
                    t.getCreatedAt(), t.getRuleSnapshot(), t.getCalculationSnapshot());
        }
    }

    public record FactView(UUID id, UUID workspaceId, UUID conversionId, UUID offerId, UUID campaignId,
                           UUID networkAccountId, String amount, String currency, String status,
                           LocalDate metricDate, Instant occurredAt, Instant approvedAt, Instant reversedAt,
                           String adjustmentApprovedAmount, String reversedAmount) {
        public static FactView from(CommissionCurrentState s) {
            return new FactView(s.getId(), s.getWorkspaceId(), s.getConversionId(), s.getOfferId(), s.getCampaignId(),
                    s.getNetworkAccountId(), money(s.getAmount()), s.getCurrency(), s.getStatus().name(),
                    s.getMetricDate(), s.getOccurredAt(), s.getApprovedAt(), s.getReversedAt(),
                    money(s.getAdjustmentApprovedAmount()), money(s.getReversedAmount()));
        }
    }

    public record ObservationView(UUID id, UUID conversionId, UUID offerId, UUID campaignId, UUID networkAccountId,
                                  String observedStatus, String rawAmount, String rawCurrency,
                                  String rawCommissionAmount, String rawCommissionCurrency,
                                  Instant conversionTime, LocalDate campaignLocalDate, LocalDate metricDate,
                                  String sourceKind, String sourceEventId, String observationFingerprint,
                                  Instant observedAt, Instant recordedAt) {
        public static ObservationView from(CommissionPlatformObservation o) {
            return new ObservationView(o.getId(), o.getConversionId(), o.getOfferId(), o.getCampaignId(),
                    o.getNetworkAccountId(), o.getObservedStatus().name(), money(o.getRawAmount()), o.getRawCurrency(),
                    money(o.getRawCommissionAmount()), o.getRawCommissionCurrency(), o.getConversionTime(),
                    o.getCampaignLocalDate(), o.getMetricDate(), o.getSourceKind().name(), o.getSourceEventId(),
                    o.getObservationFingerprint(), o.getObservedAt(), o.getRecordedAt());
        }
    }

    public record EstimateView(UUID id, UUID conversionId, UUID offerId, UUID networkAccountId, LocalDate metricDate,
                               UUID ruleId, String ruleType, String ruleVersion, String engineVersion,
                               String baseAmount, String baseCurrency, String rateApplied, String estimatedAmount,
                               String currency, String status, Instant updatedAt,
                               Map<String, Object> ruleSnapshot, Map<String, Object> calculationSnapshot) {
        public static EstimateView from(CommissionEstimate e) {
            return new EstimateView(e.getId(), e.getConversionId(), e.getOfferId(), e.getNetworkAccountId(),
                    e.getMetricDate(), e.getRuleId(), e.getRuleType(), e.getRuleVersion(), e.getEngineVersion(),
                    money(e.getBaseAmount()), e.getBaseCurrency(), money(e.getRateApplied()),
                    money(e.getEstimatedAmount()), e.getCurrency(), e.getStatus().name(), e.getUpdatedAt(),
                    e.getRuleSnapshot(), e.getCalculationSnapshot());
        }
    }

    public record AdjustmentView(UUID adjustmentId, UUID conversionId, UUID targetEntryId, String kind, String amount,
                                 String currency, String reason, String status, UUID requestedBy, Instant requestedAt,
                                 UUID decidedBy, Instant decidedAt, String decisionNote, UUID approvedEntryId,
                                 Instant createdAt) {
        public static AdjustmentView from(CommissionAdjustment a) {
            return new AdjustmentView(a.getId(), a.getConversionId(), a.getTargetEntryId(), a.getKind().name(),
                    money(a.getAmount()), a.getCurrency(), a.getReason(), a.getStatus().name(), a.getRequestedBy(),
                    a.getRequestedAt(), a.getDecidedBy(), a.getDecidedAt(), a.getDecisionNote(), a.getApprovedEntryId(),
                    a.getCreatedAt());
        }
    }

    public record ItemView(UUID entryId, String amountSnapshot, String currency, LocalDate metricDate, String status) {
        public static ItemView from(SettlementItem i) {
            return new ItemView(i.getEntryId(), money(i.getAmountSnapshot()), i.getCurrency(), i.getMetricDate(),
                    i.getStatus().name());
        }
    }

    public record SettlementSummary(UUID id, UUID networkAccountId, String currency, LocalDate periodStart,
                                    LocalDate periodEnd, String status, String expectedAmount, int transactionCount,
                                    String paidAmount, Instant openedAt, Instant closedAt, Instant voidedAt,
                                    Instant createdAt) {
        public static SettlementSummary from(Settlement s) {
            return new SettlementSummary(s.getId(), s.getNetworkAccountId(), s.getCurrency(), s.getPeriodStart(),
                    s.getPeriodEnd(), s.getStatus().name(), money(s.getExpectedAmount()), s.getTransactionCount(),
                    money(s.getPaidAmount()), s.getOpenedAt(), s.getClosedAt(), s.getVoidedAt(), s.getCreatedAt());
        }
    }

    public record SettlementDetail(UUID id, UUID networkAccountId, String currency, LocalDate periodStart,
                                   LocalDate periodEnd, String status, String expectedAmount, int transactionCount,
                                   String platformReportedAmount, String paidAmount, String externalSettlementId,
                                   LocalDate expectedPayoutDate, Instant openedAt, Instant closedAt, Instant voidedAt,
                                   String voidReason, Instant createdAt, List<ItemView> items,
                                   List<PayoutView> payouts) {
        public static SettlementDetail from(Settlement s, List<SettlementItem> items, List<PayoutRecord> payouts) {
            return new SettlementDetail(s.getId(), s.getNetworkAccountId(), s.getCurrency(), s.getPeriodStart(),
                    s.getPeriodEnd(), s.getStatus().name(), money(s.getExpectedAmount()), s.getTransactionCount(),
                    money(s.getPlatformReportedAmount()), money(s.getPaidAmount()), s.getExternalSettlementId(),
                    s.getExpectedPayoutDate(), s.getOpenedAt(), s.getClosedAt(), s.getVoidedAt(), s.getVoidReason(),
                    s.getCreatedAt(), items.stream().map(ItemView::from).toList(),
                    payouts.stream().map(PayoutView::from).toList());
        }
    }

    public record PayoutView(UUID id, UUID settlementId, UUID networkAccountId, String amount, String currency,
                             Instant paidAt, String status, Instant voidedAt, String voidReason,
                             String externalPayoutId, String method, String reference, String note, Instant createdAt) {
        public static PayoutView from(PayoutRecord p) {
            return new PayoutView(p.getId(), p.getSettlementId(), p.getNetworkAccountId(), money(p.getAmount()),
                    p.getCurrency(), p.getPaidAt(), p.getStatus().name(), p.getVoidedAt(), p.getVoidReason(),
                    p.getExternalPayoutId(), p.getMethod(), p.getReference(), p.getNote(), p.getCreatedAt());
        }
    }

    public record ReconciliationRecordView(UUID id, UUID networkAccountId, UUID settlementId, String currency,
                                           LocalDate periodStart, LocalDate periodEnd, String comparisonScope,
                                           String checkType, String expectedAmount, int expectedTransactionCount,
                                           String actualAmount, Integer actualTransactionCount, String differenceAmount,
                                           Map<String, Object> differenceDetails, String externalSettlementId,
                                           String status, String resolutionNote, UUID resolvedBy, Instant resolvedAt,
                                           UUID runId, Instant asOf, Instant createdAt) {
        public static ReconciliationRecordView from(CommissionReconciliationRecord r) {
            return new ReconciliationRecordView(r.getId(), r.getNetworkAccountId(), r.getSettlementId(),
                    r.getCurrency(), r.getPeriodStart(), r.getPeriodEnd(), r.getComparisonScope().name(),
                    r.getCheckType().name(), money(r.getExpectedAmount()), r.getExpectedTransactionCount(),
                    money(r.getActualAmount()), r.getActualTransactionCount(), money(r.getDifferenceAmount()),
                    r.getDifferenceDetails(), r.getExternalSettlementId(), r.getStatus().name(),
                    r.getResolutionNote(), r.getResolvedBy(), r.getResolvedAt(), r.getRunId(), r.getAsOf(),
                    r.getCreatedAt());
        }
    }

    public record AsOfCurrency(String currency, String approved, String reversed, String approvedAdjustments,
                               String netCommission, String settled, String actualReceived, String pendingAmount) {
    }

    public record AsOfReport(Instant asOf, LocalDate dateFrom, LocalDate dateTo, String formulaVersion,
                             List<AsOfCurrency> byCurrency) {
    }

    public record SummaryCurrency(String currency, Map<String, Object> counts, String approved, String reversed,
                                  String approvedAdjustments, String netCommission, String settled,
                                  String actualReceived) {
    }

    public record SummaryReport(LocalDate dateFrom, LocalDate dateTo, String formulaVersion,
                                List<SummaryCurrency> byCurrency) {
    }

    public record RebuildResult(int rebuilt, int mismatches) {
    }

    public record RecalculationResult(int examined, int observations, int ledgerEntries, int estimateUpdated,
                                      int unchanged, int skippedNoRule, int skippedNoBase, int skippedUnsupportedRule,
                                      int skippedRuleConflict, int skippedNotEligible, int errors) {
    }
}
