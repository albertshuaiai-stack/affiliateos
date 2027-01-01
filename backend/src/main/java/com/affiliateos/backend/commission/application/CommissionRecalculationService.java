package com.affiliateos.backend.commission.application;

import com.affiliateos.backend.affiliate.api.CommissionRuleLookup;
import com.affiliateos.backend.affiliate.api.CommissionRuleLookup.RuleSnapshot;
import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.commission.application.CommissionViews.RecalculationResult;
import com.affiliateos.backend.commission.domain.CommissionCurrentStatus;
import com.affiliateos.backend.commission.domain.CommissionEntryStatus;
import com.affiliateos.backend.commission.domain.CommissionEstimate;
import com.affiliateos.backend.commission.domain.CommissionEstimateStatus;
import com.affiliateos.backend.commission.domain.CommissionTransaction;
import com.affiliateos.backend.commission.domain.ObservationSourceKind;
import com.affiliateos.backend.commission.domain.ObservationStatus;
import com.affiliateos.backend.commission.infrastructure.CommissionEstimateRepository;
import com.affiliateos.backend.commission.infrastructure.CommissionTransactionRepository;
import com.affiliateos.backend.tracking.application.ConversionReadPort;
import com.affiliateos.backend.tracking.application.ConversionReadPort.ConversionPage;
import com.affiliateos.backend.tracking.application.ConversionReadPort.ConversionSnapshot;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import tools.jackson.databind.json.JsonMapper;

/**
 * 4.7.4 conversion recalculation (commission:manage): scans 4.6 conversions read-only in a metric_date
 * window, backfills platform observations/ledger for conversions carrying platform commission facts,
 * and computes rule-snapshot estimates (PERCENTAGE/FIXED_AMOUNT only; TIERED is skipped and reported).
 * Estimates are a mutable projection (one row per conversion), never ledger facts.
 */
@Service
public class CommissionRecalculationService {

    private static final int PAGE = 100;
    private static final int MAX_CONVERSIONS = 50_000;

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final ConversionReadPort conversionReadPort;
    private final CommissionRuleLookup ruleLookup;
    private final CommissionEstimateRepository estimateRepository;
    private final CommissionLedgerService ledgerService;
    private final CommissionTransactionRepository transactionRepository;
    private final JsonMapper jsonMapper;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public CommissionRecalculationService(WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService, ConversionReadPort conversionReadPort,
            CommissionRuleLookup ruleLookup, CommissionEstimateRepository estimateRepository,
            CommissionLedgerService ledgerService, CommissionTransactionRepository transactionRepository,
            JsonMapper jsonMapper, AuditLogService auditLogService, Clock clock) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.conversionReadPort = conversionReadPort;
        this.ruleLookup = ruleLookup;
        this.estimateRepository = estimateRepository;
        this.ledgerService = ledgerService;
        this.transactionRepository = transactionRepository;
        this.jsonMapper = jsonMapper;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    @Transactional
    public RecalculationResult recalc(UUID workspaceId, UUID actorUserId, UUID offerId, LocalDate dateFrom, LocalDate dateTo) {
        if (dateFrom == null || dateTo == null || dateFrom.isAfter(dateTo)) {
            throw new CommissionValidationException("dateFrom and dateTo are required in order.");
        }
        if (ChronoUnit.DAYS.between(dateFrom, dateTo) > 366) {
            throw new CommissionValidationException("window must be at most 366 days.");
        }
        workspaceLookup.lockForUpdate(workspaceId).orElseThrow(WorkspaceAccessDeniedException::new);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, CommissionAdjustmentService.PERM_MANAGE);
        int examined = 0, observations = 0, ledgerEntries = 0, estimateUpdated = 0, unchanged = 0;
        int skippedNoRule = 0, skippedNoBase = 0, skippedUnsupported = 0, skippedConflict = 0, skippedNotEligible = 0, errors = 0;
        int total = 0;
        Instant now = clock.instant();
        String cursor = null;
        while (true) {
            ConversionPage page = conversionReadPort.listByCampaignLocalDate(workspaceId, dateFrom, dateTo, cursor, PAGE);
            for (ConversionSnapshot c : page.items()) {
                if (offerId != null && !offerId.equals(c.offerId())) {
                    continue;
                }
                total++;
                if (total > MAX_CONVERSIONS) {
                    throw new CommissionValidationException("too many conversions in window (max 50000).");
                }
                examined++;
                try {
                    boolean reversed = "REVERSED".equals(c.status());
                    if (c.isTest() || !("PENDING".equals(c.status()) || "APPROVED".equals(c.status()) || reversed)) {
                        skippedNotEligible++;
                        continue;
                    }
                    LocalDate metricDate = c.campaignLocalDate() != null ? c.campaignLocalDate()
                            : c.conversionTime().atZone(ZoneOffset.UTC).toLocalDate();
                    if (reversed) {
                        // Platform reversal: only when an earlier platform entry exists -> PLATFORM REVERSAL entry.
                        // No prior entry -> nothing to reverse, no amount produced (skippedNotEligible).
                        List<CommissionTransaction> existing = transactionRepository
                                .findAllByWorkspaceIdAndConversionIdOrderByEntrySeqAsc(workspaceId, c.conversionId());
                        boolean hasPrior = existing.stream().anyMatch(e -> e.getEntryType() != null
                                && e.getEntryType().name().equals("PLATFORM_COMMISSION"));
                        if (!hasPrior) {
                            skippedNotEligible++;
                            continue;
                        }
                        CommissionLedgerService.IngestResult ingested = ledgerService.ingestObservation(workspaceId,
                                new CommissionLedgerService.ObservationCommand(c.conversionId(), c.offerId(),
                                        c.campaignId(), c.networkAccountId(), ObservationStatus.REVERSED,
                                        c.amount(), c.amountCurrency(), c.commissionAmount(), c.commissionCurrency(),
                                        c.conversionTime(), c.campaignLocalDate(), metricDate,
                                        ObservationSourceKind.SWEEP, null, null));
                        if (!ingested.duplicate()) {
                            observations++;
                            List<CommissionTransaction> after = transactionRepository
                                    .findAllByWorkspaceIdAndConversionIdOrderByEntrySeqAsc(workspaceId, c.conversionId());
                            ledgerEntries += Math.max(0, after.size() - existing.size());
                        }
                    } else if (c.commissionAmount() != null && c.commissionCurrency() != null) {
                        // 1) ledger backfill from platform facts on the conversion (idempotent via observation fingerprint)
                        List<CommissionTransaction> before = transactionRepository
                                .findAllByWorkspaceIdAndConversionIdOrderByEntrySeqAsc(workspaceId, c.conversionId());
                        CommissionLedgerService.IngestResult ingested = ledgerService.ingestObservation(workspaceId,
                                new CommissionLedgerService.ObservationCommand(c.conversionId(), c.offerId(),
                                        c.campaignId(), c.networkAccountId(), observationStatus(c.status()),
                                        c.amount(), c.amountCurrency(), c.commissionAmount(), c.commissionCurrency(),
                                        c.conversionTime(), c.campaignLocalDate(), metricDate,
                                        ObservationSourceKind.SWEEP, null, null));
                        if (!ingested.duplicate()) {
                            observations++;
                            List<CommissionTransaction> after = transactionRepository
                                    .findAllByWorkspaceIdAndConversionIdOrderByEntrySeqAsc(workspaceId, c.conversionId());
                            ledgerEntries += Math.max(0, after.size() - before.size());
                        }
                    }
                    // 2) rule-snapshot estimate
                    int outcome = applyEstimate(workspaceId, c, metricDate, now);
                    switch (outcome) {
                        case 1 -> estimateUpdated++;
                        case 2 -> unchanged++;
                        case 3 -> skippedNoRule++;
                        case 4 -> skippedNoBase++;
                        case 5 -> skippedUnsupported++;
                        case 6 -> skippedConflict++;
                        default -> { }
                    }
                } catch (RuntimeException exception) {
                    errors++;
                }
            }
            if (!page.hasMore() || page.nextCursor() == null) {
                break;
            }
            cursor = page.nextCursor();
        }
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("offerId", offerId == null ? "" : offerId.toString());
        metadata.put("dateFrom", dateFrom.toString());
        metadata.put("dateTo", dateTo.toString());
        metadata.put("examined", examined);
        metadata.put("observations", observations);
        metadata.put("ledgerEntries", ledgerEntries);
        metadata.put("estimateUpdated", estimateUpdated);
        metadata.put("unchanged", unchanged);
        metadata.put("skippedNoRule", skippedNoRule);
        metadata.put("skippedNoBase", skippedNoBase);
        metadata.put("skippedUnsupportedRule", skippedUnsupported);
        metadata.put("skippedRuleConflict", skippedConflict);
        metadata.put("skippedNotEligible", skippedNotEligible);
        metadata.put("errors", errors);
        auditLogService.recordSuccess(actorUserId, workspaceId, "COMMISSION_RECALCULATION_COMPLETED",
                "WORKSPACE", workspaceId.toString(), metadata);
        return new RecalculationResult(examined, observations, ledgerEntries, estimateUpdated, unchanged,
                skippedNoRule, skippedNoBase, skippedUnsupported, skippedConflict, skippedNotEligible, errors);
    }

    /** @return 1 updated, 2 unchanged, 3 noRule, 4 noBase, 5 unsupportedRule, 6 ruleConflict, 0 skipped (other). */
    private int applyEstimate(UUID workspaceId, ConversionSnapshot c, LocalDate metricDate, Instant now) {
        List<RuleSnapshot> applicable = ruleLookup.findRules(workspaceId, c.offerId()).stream()
                .filter(r -> !metricDate.isBefore(r.effectiveFrom()))
                .filter(r -> r.effectiveTo() == null || !metricDate.isAfter(r.effectiveTo()))
                .toList();
        if (applicable.isEmpty()) {
            return 3;
        }
        if (applicable.size() > 1) {
            return 6;
        }
        RuleSnapshot rule = applicable.get(0);
        boolean percentage;
        if ("PERCENTAGE".equals(rule.ruleType())) {
            percentage = true;
        } else if ("FIXED_AMOUNT".equals(rule.ruleType())) {
            percentage = false;
        } else {
            return 5;
        }
        if (rule.rate() == null || (percentage && c.amount() == null)) {
            return 4;
        }
        BigDecimal base = c.amount();
        BigDecimal rateApplied = rule.rate();
        BigDecimal estimated = percentage
                ? base.multiply(rateApplied).divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP)
                : rateApplied.setScale(6, RoundingMode.HALF_UP);
        Map<String, Object> canonical = new TreeMap<>();
        canonical.put("ruleId", rule.id().toString());
        canonical.put("ruleType", rule.ruleType());
        canonical.put("rate", rateApplied.stripTrailingZeros().toPlainString());
        canonical.put("currency", rule.currency());
        canonical.put("effectiveFrom", rule.effectiveFrom().toString());
        canonical.put("effectiveTo", rule.effectiveTo() == null ? "" : rule.effectiveTo().toString());
        canonical.put("version", rule.version());
        canonical.put("source", rule.source());
        String hash = CommissionHashes.sha256Hex(jsonMapper.writeValueAsString(canonical));
        boolean platformKnown = c.commissionAmount() != null || "APPROVED".equals(c.status()) || "REVERSED".equals(c.status());
        CommissionEstimateStatus status = platformKnown
                ? CommissionEstimateStatus.SUPERSEDED : CommissionEstimateStatus.ACTIVE;
        String ruleVersion = String.valueOf(rule.version());
        CommissionEstimate existing = estimateRepository.findByWorkspaceIdAndConversionId(workspaceId, c.conversionId())
                .orElse(null);
        if (existing != null && status == existing.getStatus()
                && hash.equals(existing.getRuleSnapshotHash())
                && existing.getEstimatedAmount().compareTo(estimated) == 0
                && existing.getCurrency().equals(rule.currency())
                && existing.getMetricDate().equals(metricDate)
                && ruleVersion.equals(existing.getRuleVersion())) {
            return 2;
        }
        CommissionEstimate estimate = existing == null ? new CommissionEstimate() : existing;
        if (existing == null) {
            estimate.setId(UUID.randomUUID());
            estimate.setWorkspaceId(workspaceId);
            estimate.setConversionId(c.conversionId());
            estimate.setCreatedAt(now);
            estimate.setEffectiveAt(metricDate.atStartOfDay(ZoneOffset.UTC).toInstant());
        }
        estimate.setOfferId(c.offerId());
        estimate.setNetworkAccountId(c.networkAccountId());
        estimate.setMetricDate(metricDate);
        estimate.setRuleId(rule.id());
        estimate.setRuleType(rule.ruleType());
        estimate.setRuleVersion(ruleVersion);
        estimate.setRuleSnapshot(canonical);
        estimate.setRuleSnapshotHash(hash);
        estimate.setEngineVersion("v1");
        estimate.setBaseAmount(base);
        estimate.setBaseCurrency(c.amountCurrency());
        estimate.setRateApplied(rateApplied);
        estimate.setEstimatedAmount(estimated);
        estimate.setCurrency(rule.currency());
        Map<String, Object> calc = new LinkedHashMap<>();
        calc.put("baseAmount", base == null ? null : base.stripTrailingZeros().toPlainString());
        calc.put("baseCurrency", c.amountCurrency());
        calc.put("rateApplied", rateApplied.stripTrailingZeros().toPlainString());
        calc.put("ruleType", rule.ruleType());
        calc.put("ruleVersion", ruleVersion);
        calc.put("estimatedAmount", estimated.stripTrailingZeros().toPlainString());
        estimate.setCalculationSnapshot(calc);
        estimate.setStatus(status);
        estimate.setRecordedAt(now);
        estimate.setUpdatedAt(now);
        estimateRepository.saveAndFlush(estimate);
        return 1;
    }

    private static ObservationStatus observationStatus(String conversionStatus) {
        return switch (conversionStatus) {
            case "APPROVED" -> ObservationStatus.APPROVED;
            case "REJECTED" -> ObservationStatus.REJECTED;
            case "REVERSED" -> ObservationStatus.REVERSED;
            default -> ObservationStatus.PENDING;
        };
    }
}
