package com.affiliateos.backend.commission.application;

import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.commission.application.CommissionViews.PayoutView;
import com.affiliateos.backend.commission.domain.PayoutRecord;
import com.affiliateos.backend.commission.domain.PayoutStatus;
import com.affiliateos.backend.commission.domain.PayoutStatusHistory;
import com.affiliateos.backend.commission.domain.Settlement;
import com.affiliateos.backend.commission.domain.SettlementStatus;
import com.affiliateos.backend.commission.domain.SettlementStatusHistory;
import com.affiliateos.backend.commission.infrastructure.PayoutRecordRepository;
import com.affiliateos.backend.commission.infrastructure.PayoutStatusHistoryRepository;
import com.affiliateos.backend.commission.infrastructure.SettlementRepository;
import com.affiliateos.backend.commission.infrastructure.SettlementStatusHistoryRepository;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** 4.7.3b payouts: record against an OPEN/PARTIALLY_PAID settlement, void with history and recompute. */
@Service
public class CommissionPayoutService {

    private static final String PERM_SETTLE = CommissionAdjustmentService.PERM_SETTLE;

    private final PayoutRecordRepository payoutRepository;
    private final PayoutStatusHistoryRepository payoutHistoryRepository;
    private final SettlementRepository settlementRepository;
    private final SettlementStatusHistoryRepository settlementHistoryRepository;
    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public CommissionPayoutService(
            PayoutRecordRepository payoutRepository,
            PayoutStatusHistoryRepository payoutHistoryRepository,
            SettlementRepository settlementRepository,
            SettlementStatusHistoryRepository settlementHistoryRepository,
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService,
            Clock clock
    ) {
        this.payoutRepository = payoutRepository;
        this.payoutHistoryRepository = payoutHistoryRepository;
        this.settlementRepository = settlementRepository;
        this.settlementHistoryRepository = settlementHistoryRepository;
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    public record PayoutCommand(BigDecimal amount, String currency, Instant paidAt, String externalPayoutId,
                                 String method, String reference, String note) {
    }

    public record PayoutResult(UUID payoutId, UUID settlementId, PayoutStatus status,
                               SettlementStatus settlementStatus, BigDecimal paidAmount) {
    }

    @Transactional
    public PayoutView record(UUID workspaceId, UUID actorUserId, UUID settlementId, PayoutCommand command) {
        lock(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, PERM_SETTLE);
        if (settlementId == null || command == null || command.amount() == null
                || command.amount().signum() <= 0 || command.amount().scale() > 6 || command.paidAt() == null) {
            throw new CommissionValidationException("amount (>0), paidAt and a settlement are required.");
        }
        Settlement settlement = settlementRepository.findByIdAndWorkspaceIdForUpdate(settlementId, workspaceId)
                .orElseThrow(SettlementNotFoundException::new);
        if (settlement.getStatus() != SettlementStatus.OPEN && settlement.getStatus() != SettlementStatus.PARTIALLY_PAID) {
            throw new InvalidSettlementStateException();
        }
        String currency = command.currency() == null ? settlement.getCurrency() : command.currency().trim().toUpperCase();
        if (!currency.matches("^[A-Z]{3}$") || !currency.equals(settlement.getCurrency())) {
            throw new CommissionCurrencyMismatchException();
        }
        BigDecimal remaining = settlement.getExpectedAmount().subtract(settlement.getPaidAmount());
        if (command.amount().compareTo(remaining) > 0) {
            throw new PayoutExceedsSettlementException();
        }
        if (command.externalPayoutId() != null && !command.externalPayoutId().isBlank()) {
            if (payoutRepository.findByWorkspaceIdAndNetworkAccountIdAndExternalPayoutIdAndStatus(
                    workspaceId, settlement.getNetworkAccountId(), command.externalPayoutId().trim(),
                    PayoutStatus.RECORDED).isPresent()) {
                throw new CommissionDataConflictException();
            }
        }
        Instant now = clock.instant();
        PayoutRecord payout = new PayoutRecord();
        payout.setId(UUID.randomUUID());
        payout.setWorkspaceId(workspaceId);
        payout.setSettlementId(settlementId);
        payout.setNetworkAccountId(settlement.getNetworkAccountId());
        payout.setAmount(command.amount());
        payout.setCurrency(currency);
        payout.setPaidAt(command.paidAt());
        payout.setStatus(PayoutStatus.RECORDED);
        payout.setExternalPayoutId(command.externalPayoutId() == null || command.externalPayoutId().isBlank()
                ? null : command.externalPayoutId().trim());
        payout.setMethod(command.method() == null || command.method().isBlank() ? null : command.method().trim().toUpperCase());
        payout.setReference(command.reference());
        payout.setNote(command.note());
        payout.setCreatedBy(actorUserId);
        payout.setEffectiveAt(command.paidAt());
        payout.setRecordedAt(now);
        payout.setCreatedAt(now);
        payout.setUpdatedAt(now);
        payoutRepository.saveAndFlush(payout);
        // 4.7.6 (D-2 / history 补齐): a RECORDED baseline history row at record time, so the as-of replay can
        // reconstruct the payout lifecycle from history alone (baseline RECORDED -> VOIDED on void). Only new
        // payouts get this row; existing rows are not migrated or backfilled (the replay baseline constant
        // RECORDED covers legacy payouts that only have a VOIDED history row).
        PayoutStatusHistory baseline = new PayoutStatusHistory();
        baseline.setId(UUID.randomUUID());
        baseline.setWorkspaceId(workspaceId);
        baseline.setPayoutId(payout.getId());
        baseline.setFromStatus(PayoutStatus.RECORDED.name());
        baseline.setToStatus(PayoutStatus.RECORDED.name());
        baseline.setReason(null);
        baseline.setActorUserId(actorUserId);
        baseline.setOccurredAt(now);
        baseline.setEffectiveAt(now);
        baseline.setRecordedAt(now);
        baseline.setCreatedAt(now);
        payoutHistoryRepository.saveAndFlush(baseline);
        SettlementStatus from = settlement.getStatus();
        BigDecimal paid = settlement.getPaidAmount().add(command.amount());
        settlement.setPaidAmount(paid);
        SettlementStatus to = paid.compareTo(settlement.getExpectedAmount()) >= 0
                ? SettlementStatus.PAID : SettlementStatus.PARTIALLY_PAID;
        settlement.setStatus(to);
        settlement.setUpdatedAt(now);
        settlementRepository.saveAndFlush(settlement);
        if (from != to) {
            settlementHistory(workspaceId, settlementId, actorUserId, from, to, now, null);
        }
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("settlementId", settlementId.toString());
        metadata.put("networkAccountId", settlement.getNetworkAccountId().toString());
        metadata.put("amount", command.amount().stripTrailingZeros().toPlainString());
        metadata.put("currency", currency);
        metadata.put("status", PayoutStatus.RECORDED.name());
        auditLogService.recordSuccess(actorUserId, workspaceId, "COMMISSION_PAYOUT_RECORDED",
                "PAYOUT_RECORD", payout.getId().toString(), metadata);
        return PayoutView.from(payout);
    }

    @Transactional
    public PayoutView voidPayout(UUID workspaceId, UUID actorUserId, UUID payoutId, String rawReason) {
        lock(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, PERM_SETTLE);
        String reason = rawReason == null ? "" : rawReason.trim();
        if (reason.isEmpty() || reason.length() > 200) {
            throw new CommissionValidationException("reason is required (<=200 characters).");
        }
        PayoutRecord payout = payoutRepository.findByIdAndWorkspaceIdForUpdate(payoutId, workspaceId)
                .orElseThrow(PayoutNotFoundException::new);
        if (payout.getStatus() != PayoutStatus.RECORDED) {
            throw new InvalidPayoutStateException();
        }
        Settlement settlement = payout.getSettlementId() == null ? null
                : settlementRepository.findByIdAndWorkspaceIdForUpdate(payout.getSettlementId(), workspaceId).orElse(null);
        if (settlement != null && (settlement.getStatus() == SettlementStatus.CLOSED
                || settlement.getStatus() == SettlementStatus.VOIDED)) {
            throw new InvalidSettlementStateException();
        }
        Instant now = clock.instant();
        payout.setStatus(PayoutStatus.VOIDED);
        payout.setVoidedAt(now);
        payout.setVoidReason(reason);
        payout.setUpdatedAt(now);
        payoutRepository.saveAndFlush(payout);
        PayoutStatusHistory history = new PayoutStatusHistory();
        history.setId(UUID.randomUUID());
        history.setWorkspaceId(workspaceId);
        history.setPayoutId(payoutId);
        history.setFromStatus(PayoutStatus.RECORDED.name());
        history.setToStatus(PayoutStatus.VOIDED.name());
        history.setReason(reason);
        history.setActorUserId(actorUserId);
        history.setOccurredAt(now);
        history.setEffectiveAt(now);
        history.setRecordedAt(now);
        history.setCreatedAt(now);
        payoutHistoryRepository.saveAndFlush(history);
        SettlementStatus settlementStatus = settlement == null ? null : settlement.getStatus();
        BigDecimal paid = settlement == null ? BigDecimal.ZERO : settlement.getPaidAmount().subtract(payout.getAmount());
        if (settlement != null) {
            SettlementStatus from = settlement.getStatus();
            settlement.setPaidAmount(paid);
            SettlementStatus to = paid.compareTo(settlement.getExpectedAmount()) >= 0
                    ? SettlementStatus.PAID
                    : (paid.signum() == 0 ? SettlementStatus.OPEN : SettlementStatus.PARTIALLY_PAID);
            settlement.setStatus(to);
            settlement.setUpdatedAt(now);
            settlementRepository.saveAndFlush(settlement);
            if (from != to) {
                settlementHistory(workspaceId, settlement.getId(), actorUserId, from, to, now, reason);
            }
            settlementStatus = to;
        }
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("settlementId", payout.getSettlementId() == null ? null : payout.getSettlementId().toString());
        metadata.put("networkAccountId", payout.getNetworkAccountId().toString());
        metadata.put("amount", payout.getAmount().stripTrailingZeros().toPlainString());
        metadata.put("currency", payout.getCurrency());
        metadata.put("status", PayoutStatus.VOIDED.name());
        auditLogService.recordSuccess(actorUserId, workspaceId, "COMMISSION_PAYOUT_VOIDED",
                "PAYOUT_RECORD", payoutId.toString(), metadata);
        return PayoutView.from(payout);
    }

    private void settlementHistory(UUID workspaceId, UUID settlementId, UUID actorUserId, SettlementStatus from,
                                   SettlementStatus to, Instant now, String reason) {
        SettlementStatusHistory history = new SettlementStatusHistory();
        history.setId(UUID.randomUUID());
        history.setSettlementId(settlementId);
        history.setWorkspaceId(workspaceId);
        history.setFromStatus(from.name());
        history.setToStatus(to.name());
        history.setReason(reason);
        history.setActorUserId(actorUserId);
        history.setOccurredAt(now);
        history.setEffectiveAt(now);
        history.setRecordedAt(now);
        history.setCreatedAt(now);
        settlementHistoryRepository.saveAndFlush(history);
    }

    private void lock(UUID workspaceId) {
        workspaceLookup.lockForUpdate(workspaceId).orElseThrow(WorkspaceAccessDeniedException::new);
    }
}
