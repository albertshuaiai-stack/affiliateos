package com.affiliateos.backend.commission.application;

import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.commission.application.CommissionViews.ReconciliationRecordView;
import com.affiliateos.backend.commission.domain.CommissionEntryStatus;
import com.affiliateos.backend.commission.domain.CommissionReconCheckType;
import com.affiliateos.backend.commission.domain.CommissionReconRecordStatus;
import com.affiliateos.backend.commission.domain.CommissionReconScope;
import com.affiliateos.backend.commission.domain.CommissionReconciliationRecord;
import com.affiliateos.backend.commission.domain.Settlement;
import com.affiliateos.backend.commission.infrastructure.CommissionReconciliationRecordRepository;
import com.affiliateos.backend.commission.infrastructure.CommissionTransactionRepository;
import com.affiliateos.backend.commission.infrastructure.SettlementRepository;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 4.7.3b commission reconciliation: create expected-vs-platform records and resolve mismatches. */
@Service
public class CommissionReconciliationService {

    private static final String PERM_MANAGE = CommissionAdjustmentService.PERM_MANAGE;

    private final CommissionReconciliationRecordRepository recordRepository;
    private final CommissionTransactionRepository transactionRepository;
    private final SettlementRepository settlementRepository;
    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public CommissionReconciliationService(CommissionReconciliationRecordRepository recordRepository,
            CommissionTransactionRepository transactionRepository, SettlementRepository settlementRepository,
            WorkspaceLookup workspaceLookup, WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService, Clock clock) {
        this.recordRepository = recordRepository;
        this.transactionRepository = transactionRepository;
        this.settlementRepository = settlementRepository;
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    public record CreateCommand(UUID networkAccountId, String currency, LocalDate periodStart, LocalDate periodEnd,
                                String comparisonScope, UUID settlementId, String externalSettlementId,
                                BigDecimal platformReportedAmount, String platformReportedCurrency,
                                Integer platformReportedTransactionCount, Instant asOf,
                                Map<String, Object> differenceDetails, UUID runId) {
    }

    @Transactional
    public ReconciliationRecordView create(UUID workspaceId, UUID actorUserId, CreateCommand command) {
        lock(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, PERM_MANAGE);
        if (command == null || command.networkAccountId() == null || command.currency() == null
                || command.periodStart() == null || command.periodEnd() == null
                || command.periodStart().isAfter(command.periodEnd())
                || command.platformReportedAmount() == null || command.comparisonScope() == null) {
            throw new CommissionValidationException("networkAccountId, currency, period, comparisonScope and platformReportedAmount are required.");
        }
        String currency = command.currency().trim().toUpperCase(Locale.ROOT);
        if (!currency.matches("^[A-Z]{3}$")) {
            throw new CommissionValidationException("currency must be an ISO-4217 code.");
        }
        if (!currency.equals(requestedCurrency(command.platformReportedCurrency()))) {
            throw new CommissionCurrencyMismatchException();
        }
        if (command.platformReportedAmount().scale() > 6) {
            throw new CommissionValidationException("platformReportedAmount must have at most 6 decimal places.");
        }
        CommissionReconScope scope;
        try {
            scope = CommissionReconScope.valueOf(command.comparisonScope().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new InvalidReconciliationScopeException();
        }
        Instant now = clock.instant();
        Instant asOf = command.asOf() == null ? now : command.asOf();
        if (asOf.isBefore(command.periodEnd().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant())) {
            throw new AsOfOutOfRangeException();
        }
        if (asOf.isAfter(now.plusSeconds(300))) {
            throw new AsOfOutOfRangeException();
        }
        BigDecimal expectedAmount;
        int expectedCount;
        if (scope == CommissionReconScope.SETTLEMENT) {
            if (command.settlementId() == null) {
                throw new InvalidReconciliationScopeException();
            }
            Settlement settlement = settlementRepository.findByIdAndWorkspaceId(command.settlementId(), workspaceId)
                    .orElseThrow(SettlementNotFoundException::new);
            if (!settlement.getNetworkAccountId().equals(command.networkAccountId())
                    || !settlement.getCurrency().equals(currency)
                    || !settlement.getPeriodStart().equals(command.periodStart())
                    || !settlement.getPeriodEnd().equals(command.periodEnd())) {
                throw new InvalidReconciliationScopeException();
            }
            expectedAmount = settlement.getExpectedAmount();
            expectedCount = settlement.getTransactionCount();
        } else {
            if (command.settlementId() != null) {
                throw new InvalidReconciliationScopeException();
            }
            BigDecimal total = BigDecimal.ZERO;
            int count = 0;
            for (var entry : transactionRepository
                    .findAllByWorkspaceIdAndNetworkAccountIdAndCurrencyAndStatusInOrderByMetricDateAscEntrySeqAsc(
                            workspaceId, command.networkAccountId(), currency,
                            List.of(CommissionEntryStatus.APPROVED, CommissionEntryStatus.POSTED))) {
                if (!entry.getMetricDate().isBefore(command.periodStart()) && !entry.getMetricDate().isAfter(command.periodEnd())) {
                    total = total.add(entry.getAmount());
                    count++;
                }
            }
            expectedAmount = total;
            expectedCount = count;
        }
        if (recordRepository.existsByWorkspaceIdAndNetworkAccountIdAndCurrencyAndPeriodStartAndPeriodEndAndComparisonScopeAndAsOf(
                workspaceId, command.networkAccountId(), currency, command.periodStart(), command.periodEnd(), scope, asOf)) {
            throw new CommissionDataConflictException();
        }
        BigDecimal difference = command.platformReportedAmount().subtract(expectedAmount);
        CommissionReconRecordStatus status = difference.signum() == 0
                ? CommissionReconRecordStatus.MATCHED : CommissionReconRecordStatus.MISMATCH;
        CommissionReconciliationRecord record = new CommissionReconciliationRecord();
        record.setId(UUID.randomUUID());
        record.setWorkspaceId(workspaceId);
        record.setNetworkAccountId(command.networkAccountId());
        record.setSettlementId(command.settlementId());
        record.setCurrency(currency);
        record.setPeriodStart(command.periodStart());
        record.setPeriodEnd(command.periodEnd());
        record.setComparisonScope(scope);
        record.setCheckType(CommissionReconCheckType.PLATFORM_VS_INTERNAL);
        record.setExpectedAmount(expectedAmount);
        record.setExpectedTransactionCount(expectedCount);
        record.setActualAmount(command.platformReportedAmount());
        record.setActualTransactionCount(command.platformReportedTransactionCount());
        record.setDifferenceAmount(difference);
        record.setDifferenceDetails(command.differenceDetails());
        record.setExternalSettlementId(command.externalSettlementId());
        record.setStatus(status);
        record.setRunId(command.runId());
        record.setAsOf(asOf);
        record.setEffectiveAt(now);
        record.setRecordedAt(now);
        record.setCreatedBy(actorUserId);
        record.setCreatedAt(now);
        record.setUpdatedAt(now);
        recordRepository.saveAndFlush(record);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("networkAccountId", command.networkAccountId().toString());
        metadata.put("currency", currency);
        metadata.put("periodStart", command.periodStart().toString());
        metadata.put("periodEnd", command.periodEnd().toString());
        metadata.put("comparisonScope", scope.name());
        metadata.put("status", status.name());
        metadata.put("differenceAmount", difference.stripTrailingZeros().toPlainString());
        auditLogService.recordSuccess(actorUserId, workspaceId, "COMMISSION_RECONCILIATION_CREATED",
                "COMMISSION_RECONCILIATION", record.getId().toString(), metadata);
        return ReconciliationRecordView.from(record);
    }

    @Transactional
    public ReconciliationRecordView resolve(UUID workspaceId, UUID actorUserId, UUID recordId, String resolution,
                                            String note) {
        lock(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, PERM_MANAGE);
        CommissionReconciliationRecord record = recordRepository.findByIdAndWorkspaceIdForUpdate(recordId, workspaceId)
                .orElseThrow(CommissionReconciliationNotFoundException::new);
        if (record.getStatus() != CommissionReconRecordStatus.MISMATCH) {
            throw new InvalidCommissionReconciliationStateException();
        }
        String normalized = resolution == null ? "" : resolution.trim().toUpperCase(Locale.ROOT);
        CommissionReconRecordStatus target;
        if ("RESOLVED".equals(normalized)) {
            target = CommissionReconRecordStatus.RESOLVED;
        } else if ("IGNORED".equals(normalized)) {
            target = CommissionReconRecordStatus.IGNORED;
        } else {
            throw new CommissionValidationException("resolution must be RESOLVED or IGNORED.");
        }
        Instant now = clock.instant();
        CommissionReconRecordStatus previous = record.getStatus();
        record.setStatus(target);
        record.setResolutionNote(note == null || note.isBlank() ? null : note.trim());
        record.setResolvedBy(actorUserId);
        record.setResolvedAt(now);
        record.setUpdatedAt(now);
        recordRepository.saveAndFlush(record);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("networkAccountId", record.getNetworkAccountId().toString());
        metadata.put("currency", record.getCurrency());
        metadata.put("fromStatus", previous.name());
        metadata.put("toStatus", target.name());
        metadata.put("differenceAmount", record.getDifferenceAmount().stripTrailingZeros().toPlainString());
        auditLogService.recordSuccess(actorUserId, workspaceId, "COMMISSION_RECONCILIATION_RESOLVED",
                "COMMISSION_RECONCILIATION", record.getId().toString(), metadata);
        return ReconciliationRecordView.from(record);
    }

    private static String requestedCurrency(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new CommissionValidationException("platformReportedCurrency is required.");
        }
        return raw.trim().toUpperCase(Locale.ROOT);
    }

    private void lock(UUID workspaceId) {
        workspaceLookup.lockForUpdate(workspaceId).orElseThrow(WorkspaceAccessDeniedException::new);
    }
}
