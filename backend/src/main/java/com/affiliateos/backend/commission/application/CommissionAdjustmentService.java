package com.affiliateos.backend.commission.application;

import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.commission.domain.CommissionAdjustment;
import com.affiliateos.backend.commission.domain.CommissionAdjustmentKind;
import com.affiliateos.backend.commission.domain.CommissionAdjustmentStatus;
import com.affiliateos.backend.commission.domain.CommissionCurrentState;
import com.affiliateos.backend.commission.domain.CommissionEntryStatus;
import com.affiliateos.backend.commission.domain.CommissionEntryType;
import com.affiliateos.backend.commission.domain.CommissionOrigin;
import com.affiliateos.backend.commission.domain.CommissionTransaction;
import com.affiliateos.backend.commission.infrastructure.CommissionAdjustmentRepository;
import com.affiliateos.backend.commission.infrastructure.CommissionCurrentStateRepository;
import com.affiliateos.backend.commission.infrastructure.CommissionTransactionRepository;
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
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 4.7.3b commission adjustments: request (commission:manage), four-eyes approve/reject
 * (commission:settle, decided_by != requested_by), cancel (requester only). Approval posts
 * exactly one ADJUSTMENT/REVERSAL ledger entry and updates the projection in the same tx.
 */
@Service
public class CommissionAdjustmentService {

    public static final String PERM_READ = "commission:read";
    public static final String PERM_MANAGE = "commission:manage";
    public static final String PERM_SETTLE = "commission:settle";

    private final CommissionAdjustmentRepository adjustmentRepository;
    private final CommissionTransactionRepository transactionRepository;
    private final CommissionCurrentStateRepository stateRepository;
    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public CommissionAdjustmentService(
            CommissionAdjustmentRepository adjustmentRepository,
            CommissionTransactionRepository transactionRepository,
            CommissionCurrentStateRepository stateRepository,
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService,
            Clock clock
    ) {
        this.adjustmentRepository = adjustmentRepository;
        this.transactionRepository = transactionRepository;
        this.stateRepository = stateRepository;
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    /** kind is the raw request value (ADJUSTMENT|REVERSAL) so web controllers never touch domain types (R7). */
    public record RequestCommand(UUID targetEntryId, String kind, BigDecimal amount,
                                 String currency, String reason, String idempotencyKey) {
    }

    private static CommissionAdjustmentKind parseKind(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new CommissionValidationException("kind is required (ADJUSTMENT or REVERSAL).");
        }
        try {
            return CommissionAdjustmentKind.valueOf(raw.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new CommissionValidationException("kind must be ADJUSTMENT or REVERSAL.");
        }
    }

    public record AdjustmentResult(UUID adjustmentId, CommissionAdjustmentStatus status, UUID entryId, LocalDate metricDate) {
    }

    @Transactional
    public AdjustmentResult request(UUID workspaceId, UUID actorUserId, RequestCommand command) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, PERM_MANAGE);
        if (command == null || command.targetEntryId() == null || command.kind() == null
                || command.amount() == null || command.amount().signum() == 0) {
            throw new CommissionValidationException("targetEntryId, kind and a non-zero amount are required.");
        }
        CommissionAdjustmentKind kind = parseKind(command.kind());
        String reason = command.reason() == null ? "" : command.reason().trim();
        if (reason.length() < 10 || reason.length() > 500) {
            throw new CommissionValidationException("reason must be 10-500 characters.");
        }
        if (command.amount().scale() > 6) {
            throw new CommissionValidationException("amount must have at most 6 decimal places.");
        }
        if (command.idempotencyKey() != null && command.idempotencyKey().length() > 200) {
            throw new CommissionValidationException("idempotencyKey is too long.");
        }
        if (command.idempotencyKey() != null) {
            var existing = adjustmentRepository.findByWorkspaceIdAndIdempotencyKey(workspaceId, command.idempotencyKey());
            if (existing.isPresent()) {
                CommissionAdjustment found = existing.get();
                return new AdjustmentResult(found.getId(), found.getStatus(), found.getApprovedEntryId(), null);
            }
        }
        CommissionTransaction target = transactionRepository.findByIdAndWorkspaceId(command.targetEntryId(), workspaceId)
                .orElseThrow(CommissionTransactionNotFoundException::new);
        String currency = command.currency() == null || command.currency().isBlank()
                ? target.getCurrency() : command.currency().trim().toUpperCase();
        if (!currency.matches("^[A-Z]{3}$") || !currency.equals(target.getCurrency())) {
            throw new CommissionCurrencyMismatchException();
        }
        if (kind == CommissionAdjustmentKind.ADJUSTMENT) {
            if (target.getEntryType() != CommissionEntryType.PLATFORM_COMMISSION
                    || (target.getStatus() != CommissionEntryStatus.APPROVED && target.getStatus() != CommissionEntryStatus.PENDING)) {
                throw new InvalidAdjustmentTargetException();
            }
        } else {
            if (target.getEntryType() != CommissionEntryType.ADJUSTMENT || target.getStatus() != CommissionEntryStatus.POSTED
                    || command.amount().compareTo(target.getAmount().negate()) != 0) {
                throw new InvalidAdjustmentTargetException();
            }
        }
        Instant now = clock.instant();
        CommissionAdjustment adjustment = new CommissionAdjustment();
        adjustment.setId(UUID.randomUUID());
        adjustment.setWorkspaceId(workspaceId);
        adjustment.setConversionId(target.getConversionId());
        adjustment.setTargetEntryId(target.getId());
        adjustment.setKind(kind);
        adjustment.setAmount(command.amount());
        adjustment.setCurrency(currency);
        adjustment.setReason(reason);
        adjustment.setStatus(CommissionAdjustmentStatus.PENDING);
        adjustment.setRequestedBy(actorUserId);
        adjustment.setRequestedAt(now);
        adjustment.setIdempotencyKey(command.idempotencyKey());
        adjustment.setEffectiveAt(now);
        adjustment.setRecordedAt(now);
        adjustment.setCreatedAt(now);
        adjustment.setUpdatedAt(now);
        adjustmentRepository.saveAndFlush(adjustment);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("conversionId", target.getConversionId().toString());
        metadata.put("targetEntryId", target.getId().toString());
        metadata.put("kind", kind.name());
        metadata.put("amount", command.amount().stripTrailingZeros().toPlainString());
        metadata.put("currency", currency);
        metadata.put("status", CommissionAdjustmentStatus.PENDING.name());
        auditLogService.recordSuccess(actorUserId, workspaceId, "COMMISSION_ADJUSTMENT_REQUESTED",
                "COMMISSION_ADJUSTMENT", adjustment.getId().toString(), metadata);
        return new AdjustmentResult(adjustment.getId(), adjustment.getStatus(), null, null);
    }

    @Transactional
    public AdjustmentResult approve(UUID workspaceId, UUID actorUserId, UUID adjustmentId, String note) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, PERM_SETTLE);
        CommissionAdjustment adjustment = adjustmentRepository.findByIdAndWorkspaceIdForUpdate(adjustmentId, workspaceId)
                .orElseThrow(CommissionAdjustmentNotFoundException::new);
        if (adjustment.getStatus() != CommissionAdjustmentStatus.PENDING) {
            throw new InvalidAdjustmentStateException();
        }
        if (Objects.equals(adjustment.getRequestedBy(), actorUserId)) {
            throw new FourEyesViolationException();
        }
        Instant now = clock.instant();
        List<CommissionTransaction> entries = transactionRepository
                .findAllByWorkspaceIdAndConversionIdOrderByEntrySeqAsc(workspaceId, adjustment.getConversionId());
        int nextSeq = entries.isEmpty() ? 1 : entries.get(entries.size() - 1).getEntrySeq() + 1;
        LocalDate metricDate = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        CommissionTransaction target = transactionRepository.findByIdAndWorkspaceId(adjustment.getTargetEntryId(), workspaceId)
                .orElseThrow(CommissionTransactionNotFoundException::new);
        CommissionTransaction entry = new CommissionTransaction();
        entry.setId(UUID.randomUUID());
        entry.setWorkspaceId(workspaceId);
        entry.setConversionId(adjustment.getConversionId());
        entry.setOfferId(target.getOfferId());
        entry.setCampaignId(target.getCampaignId());
        entry.setNetworkAccountId(target.getNetworkAccountId());
        entry.setEntryType(adjustment.getKind() == CommissionAdjustmentKind.REVERSAL
                ? CommissionEntryType.REVERSAL : CommissionEntryType.ADJUSTMENT);
        entry.setEntrySeq(nextSeq);
        entry.setStatus(CommissionEntryStatus.POSTED);
        entry.setOrigin(CommissionOrigin.MANUAL);
        entry.setAmount(adjustment.getAmount());
        entry.setCurrency(adjustment.getCurrency());
        entry.setMetricDate(metricDate);
        entry.setOccurredAt(now);
        entry.setTargetEntryId(adjustment.getTargetEntryId());
        entry.setAdjustmentId(adjustment.getId());
        entry.setReason(adjustment.getReason());
        entry.setCreatedBy(adjustment.getRequestedBy());
        entry.setEffectiveAt(now);
        entry.setRecordedAt(now);
        entry.setCreatedAt(now);
        transactionRepository.saveAndFlush(entry);
        adjustment.setStatus(CommissionAdjustmentStatus.APPROVED);
        adjustment.setDecidedBy(actorUserId);
        adjustment.setDecidedAt(now);
        adjustment.setDecisionNote(note == null || note.isBlank() ? null : note.trim());
        adjustment.setApprovedEntryId(entry.getId());
        adjustment.setUpdatedAt(now);
        adjustmentRepository.saveAndFlush(adjustment);
        CommissionCurrentState state = stateRepository
                .findByWorkspaceIdAndConversionId(workspaceId, adjustment.getConversionId()).orElse(null);
        if (state != null) {
            if (entry.getEntryType() == CommissionEntryType.ADJUSTMENT) {
                state.setAdjustmentApprovedAmount(state.getAdjustmentApprovedAmount().add(entry.getAmount()));
            } else {
                state.setReversedAmount(state.getReversedAmount().add(entry.getAmount().negate()));
            }
            state.setLatestEntryId(entry.getId());
            state.setUpdatedAt(now);
            stateRepository.saveAndFlush(state);
        }
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("conversionId", adjustment.getConversionId().toString());
        metadata.put("kind", adjustment.getKind().name());
        metadata.put("amount", adjustment.getAmount().stripTrailingZeros().toPlainString());
        metadata.put("currency", adjustment.getCurrency());
        metadata.put("status", CommissionAdjustmentStatus.APPROVED.name());
        metadata.put("entryId", entry.getId().toString());
        auditLogService.recordSuccess(actorUserId, workspaceId, "COMMISSION_ADJUSTMENT_APPROVED",
                "COMMISSION_ADJUSTMENT", adjustment.getId().toString(), metadata);
        return new AdjustmentResult(adjustment.getId(), adjustment.getStatus(), entry.getId(), metricDate);
    }

    @Transactional
    public AdjustmentResult reject(UUID workspaceId, UUID actorUserId, UUID adjustmentId, String note) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, PERM_SETTLE);
        CommissionAdjustment adjustment = adjustmentRepository.findByIdAndWorkspaceIdForUpdate(adjustmentId, workspaceId)
                .orElseThrow(CommissionAdjustmentNotFoundException::new);
        if (adjustment.getStatus() != CommissionAdjustmentStatus.PENDING) {
            throw new InvalidAdjustmentStateException();
        }
        if (Objects.equals(adjustment.getRequestedBy(), actorUserId)) {
            throw new FourEyesViolationException();
        }
        Instant now = clock.instant();
        adjustment.setStatus(CommissionAdjustmentStatus.REJECTED);
        adjustment.setDecidedBy(actorUserId);
        adjustment.setDecidedAt(now);
        adjustment.setDecisionNote(note == null || note.isBlank() ? null : note.trim());
        adjustment.setUpdatedAt(now);
        adjustmentRepository.saveAndFlush(adjustment);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("conversionId", adjustment.getConversionId().toString());
        metadata.put("kind", adjustment.getKind().name());
        metadata.put("amount", adjustment.getAmount().stripTrailingZeros().toPlainString());
        metadata.put("currency", adjustment.getCurrency());
        metadata.put("status", CommissionAdjustmentStatus.REJECTED.name());
        auditLogService.recordSuccess(actorUserId, workspaceId, "COMMISSION_ADJUSTMENT_REJECTED",
                "COMMISSION_ADJUSTMENT", adjustment.getId().toString(), metadata);
        return new AdjustmentResult(adjustment.getId(), adjustment.getStatus(), null, null);
    }

    @Transactional
    public AdjustmentResult cancel(UUID workspaceId, UUID actorUserId, UUID adjustmentId, String reason) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, PERM_MANAGE);
        CommissionAdjustment adjustment = adjustmentRepository.findByIdAndWorkspaceIdForUpdate(adjustmentId, workspaceId)
                .orElseThrow(CommissionAdjustmentNotFoundException::new);
        if (adjustment.getStatus() != CommissionAdjustmentStatus.PENDING) {
            throw new InvalidAdjustmentStateException();
        }
        if (!Objects.equals(adjustment.getRequestedBy(), actorUserId)) {
            throw new WorkspaceAccessDeniedException();
        }
        Instant now = clock.instant();
        adjustment.setStatus(CommissionAdjustmentStatus.CANCELLED);
        adjustment.setUpdatedAt(now);
        adjustmentRepository.saveAndFlush(adjustment);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("conversionId", adjustment.getConversionId().toString());
        metadata.put("kind", adjustment.getKind().name());
        metadata.put("amount", adjustment.getAmount().stripTrailingZeros().toPlainString());
        metadata.put("currency", adjustment.getCurrency());
        metadata.put("status", CommissionAdjustmentStatus.CANCELLED.name());
        auditLogService.recordSuccess(actorUserId, workspaceId, "COMMISSION_ADJUSTMENT_CANCELLED",
                "COMMISSION_ADJUSTMENT", adjustment.getId().toString(), metadata);
        return new AdjustmentResult(adjustment.getId(), adjustment.getStatus(), null, null);
    }

    private void lockWorkspace(UUID workspaceId) {
        workspaceLookup.lockForUpdate(workspaceId).orElseThrow(WorkspaceAccessDeniedException::new);
    }
}
