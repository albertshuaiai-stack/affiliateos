package com.affiliateos.backend.commission.application;

import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.commission.domain.CommissionEntryStatus;
import com.affiliateos.backend.commission.domain.CommissionTransaction;
import com.affiliateos.backend.commission.domain.PayoutRecord;
import com.affiliateos.backend.commission.domain.PayoutStatus;
import com.affiliateos.backend.commission.application.CommissionViews.SettlementDetail;
import com.affiliateos.backend.commission.domain.Settlement;
import com.affiliateos.backend.commission.domain.SettlementItem;
import com.affiliateos.backend.commission.domain.SettlementItemStatus;
import com.affiliateos.backend.commission.domain.SettlementStatus;
import com.affiliateos.backend.commission.domain.SettlementStatusHistory;
import com.affiliateos.backend.commission.infrastructure.CommissionTransactionRepository;
import com.affiliateos.backend.commission.infrastructure.PayoutRecordRepository;
import com.affiliateos.backend.commission.infrastructure.SettlementItemRepository;
import com.affiliateos.backend.commission.infrastructure.SettlementRepository;
import com.affiliateos.backend.commission.infrastructure.SettlementStatusHistoryRepository;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 4.7.3b settlements: DRAFT aggregation, refresh, OPEN freezing, void, close; item snapshots. */
@Service
public class CommissionSettlementService {

    private static final String PERM_SETTLE = CommissionAdjustmentService.PERM_SETTLE;

    private final SettlementRepository settlementRepository;
    private final SettlementItemRepository itemRepository;
    private final SettlementStatusHistoryRepository historyRepository;
    private final CommissionTransactionRepository transactionRepository;
    private final PayoutRecordRepository payoutRepository;
    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public CommissionSettlementService(
            SettlementRepository settlementRepository,
            SettlementItemRepository itemRepository,
            SettlementStatusHistoryRepository historyRepository,
            CommissionTransactionRepository transactionRepository,
            PayoutRecordRepository payoutRepository,
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService,
            Clock clock
    ) {
        this.settlementRepository = settlementRepository;
        this.itemRepository = itemRepository;
        this.historyRepository = historyRepository;
        this.transactionRepository = transactionRepository;
        this.payoutRepository = payoutRepository;
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    @Transactional
    public SettlementDetail create(UUID workspaceId, UUID actorUserId, UUID networkAccountId, String rawCurrency,
                             LocalDate periodStart, LocalDate periodEnd) {
        lock(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, PERM_SETTLE);
        if (networkAccountId == null || periodStart == null || periodEnd == null
                || periodStart.isAfter(periodEnd) || rawCurrency == null) {
            throw new CommissionValidationException("networkAccountId, currency and a valid period are required.");
        }
        String currency = rawCurrency.trim().toUpperCase();
        if (!currency.matches("^[A-Z]{3}$")) {
            throw new CommissionValidationException("currency must be an ISO-4217 code.");
        }
        if (settlementRepository.findByWorkspaceIdAndNetworkAccountIdAndCurrencyAndPeriodStartAndPeriodEndAndStatusNot(
                workspaceId, networkAccountId, currency, periodStart, periodEnd, SettlementStatus.VOIDED).isPresent()) {
            throw new SettlementAlreadyExistsException();
        }
        List<CommissionTransaction> eligible = eligibleEntries(workspaceId, networkAccountId, currency, periodStart, periodEnd);
        if (eligible.isEmpty()) {
            throw new NoEligibleTransactionsException();
        }
        Instant now = clock.instant();
        BigDecimal expected = sum(eligible);
        Settlement settlement = new Settlement();
        settlement.setId(UUID.randomUUID());
        settlement.setWorkspaceId(workspaceId);
        settlement.setNetworkAccountId(networkAccountId);
        settlement.setCurrency(currency);
        settlement.setPeriodStart(periodStart);
        settlement.setPeriodEnd(periodEnd);
        settlement.setStatus(SettlementStatus.DRAFT);
        settlement.setExpectedAmount(expected);
        settlement.setTransactionCount(eligible.size());
        settlement.setPaidAmount(BigDecimal.ZERO);
        settlement.setCreatedBy(actorUserId);
        settlement.setEffectiveAt(now);
        settlement.setRecordedAt(now);
        settlement.setCreatedAt(now);
        settlement.setUpdatedAt(now);
        settlementRepository.saveAndFlush(settlement);
        for (CommissionTransaction entry : eligible) {
            itemRepository.saveAndFlush(newItem(workspaceId, settlement.getId(), entry, now));
        }
        audit(actorUserId, workspaceId, "COMMISSION_SETTLEMENT_CREATED", settlement, null, "DRAFT");
        return detail(workspaceId, settlement);
    }

    @Transactional
    public SettlementDetail refresh(UUID workspaceId, UUID actorUserId, UUID settlementId) {
        lock(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, PERM_SETTLE);
        Settlement settlement = settlementRepository.findByIdAndWorkspaceIdForUpdate(settlementId, workspaceId)
                .orElseThrow(SettlementNotFoundException::new);
        if (settlement.getStatus() != SettlementStatus.DRAFT) {
            throw new InvalidSettlementStateException();
        }
        Instant now = clock.instant();
        Set<UUID> existingEntries = new HashSet<>();
        for (SettlementItem item : itemRepository.findAllBySettlementId(settlementId)) {
            existingEntries.add(item.getEntryId());
        }
        Set<UUID> activeElsewhere = new HashSet<>();
        for (SettlementItem item : itemRepository.findAllByWorkspaceIdAndStatus(workspaceId, SettlementItemStatus.ACTIVE)) {
            activeElsewhere.add(item.getEntryId());
        }
        List<CommissionTransaction> eligible = eligibleEntries(workspaceId, settlement.getNetworkAccountId(),
                settlement.getCurrency(), settlement.getPeriodStart(), settlement.getPeriodEnd());
        List<CommissionTransaction> toAdd = new ArrayList<>();
        for (CommissionTransaction entry : eligible) {
            if (!existingEntries.contains(entry.getId()) && !activeElsewhere.contains(entry.getId())) {
                toAdd.add(entry);
            }
        }
        for (CommissionTransaction entry : toAdd) {
            itemRepository.saveAndFlush(newItem(workspaceId, settlementId, entry, now));
        }
        List<SettlementItem> active = itemRepository.findAllBySettlementIdAndStatus(settlementId, SettlementItemStatus.ACTIVE);
        BigDecimal expected = BigDecimal.ZERO;
        for (SettlementItem item : active) {
            expected = expected.add(item.getAmountSnapshot());
        }
        settlement.setExpectedAmount(expected);
        settlement.setTransactionCount(active.size());
        settlement.setUpdatedAt(now);
        settlementRepository.saveAndFlush(settlement);
        audit(actorUserId, workspaceId, "COMMISSION_SETTLEMENT_REFRESHED", settlement,
                SettlementStatus.DRAFT.name(), SettlementStatus.DRAFT.name());
        return detail(workspaceId, settlement);
    }

    @Transactional
    public SettlementDetail open(UUID workspaceId, UUID actorUserId, UUID settlementId) {
        lock(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, PERM_SETTLE);
        Settlement settlement = settlementRepository.findByIdAndWorkspaceIdForUpdate(settlementId, workspaceId)
                .orElseThrow(SettlementNotFoundException::new);
        if (settlement.getStatus() != SettlementStatus.DRAFT) {
            throw new InvalidSettlementStateException();
        }
        if (settlement.getTransactionCount() == 0 || settlement.getExpectedAmount().signum() == 0) {
            throw new SettlementEmptyException();
        }
        Instant now = clock.instant();
        transition(workspaceId, actorUserId, settlement, SettlementStatus.OPEN, now, null);
        settlement.setOpenedAt(now);
        settlementRepository.saveAndFlush(settlement);
        audit(actorUserId, workspaceId, "COMMISSION_SETTLEMENT_OPENED", settlement,
                SettlementStatus.DRAFT.name(), SettlementStatus.OPEN.name());
        return detail(workspaceId, settlement);
    }

    @Transactional
    public SettlementDetail voidSettlement(UUID workspaceId, UUID actorUserId, UUID settlementId, String rawReason) {
        lock(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, PERM_SETTLE);
        String reason = rawReason == null ? "" : rawReason.trim();
        if (reason.isEmpty() || reason.length() > 200) {
            throw new CommissionValidationException("reason is required (<=200 characters).");
        }
        Settlement settlement = settlementRepository.findByIdAndWorkspaceIdForUpdate(settlementId, workspaceId)
                .orElseThrow(SettlementNotFoundException::new);
        if (settlement.getStatus() != SettlementStatus.DRAFT && settlement.getStatus() != SettlementStatus.OPEN) {
            throw new InvalidSettlementStateException();
        }
        List<PayoutRecord> recorded = payoutRepository
                .findAllByWorkspaceIdAndSettlementIdAndStatus(workspaceId, settlementId, PayoutStatus.RECORDED);
        if (!recorded.isEmpty()) {
            throw new InvalidSettlementStateException();
        }
        Instant now = clock.instant();
        SettlementStatus from = settlement.getStatus();
        for (SettlementItem item : itemRepository.findAllBySettlementIdAndStatus(settlementId, SettlementItemStatus.ACTIVE)) {
            item.setStatus(SettlementItemStatus.VOIDED);
            item.setVoidedAt(now);
            itemRepository.saveAndFlush(item);
        }
        transition(workspaceId, actorUserId, settlement, SettlementStatus.VOIDED, now, reason);
        settlement.setVoidedAt(now);
        settlement.setVoidReason(reason);
        settlementRepository.saveAndFlush(settlement);
        audit(actorUserId, workspaceId, "COMMISSION_SETTLEMENT_VOIDED", settlement, from.name(),
                SettlementStatus.VOIDED.name());
        return detail(workspaceId, settlement);
    }

    @Transactional
    public SettlementDetail close(UUID workspaceId, UUID actorUserId, UUID settlementId) {
        lock(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, PERM_SETTLE);
        Settlement settlement = settlementRepository.findByIdAndWorkspaceIdForUpdate(settlementId, workspaceId)
                .orElseThrow(SettlementNotFoundException::new);
        if (settlement.getStatus() != SettlementStatus.PAID) {
            if (settlement.getStatus() == SettlementStatus.OPEN || settlement.getStatus() == SettlementStatus.PARTIALLY_PAID) {
                throw new SettlementNotPaidException();
            }
            throw new InvalidSettlementStateException();
        }
        Instant now = clock.instant();
        transition(workspaceId, actorUserId, settlement, SettlementStatus.CLOSED, now, null);
        settlement.setClosedAt(now);
        settlementRepository.saveAndFlush(settlement);
        audit(actorUserId, workspaceId, "COMMISSION_SETTLEMENT_CLOSED", settlement,
                SettlementStatus.PAID.name(), SettlementStatus.CLOSED.name());
        return detail(workspaceId, settlement);
    }

    private List<CommissionTransaction> eligibleEntries(UUID workspaceId, UUID networkAccountId, String currency,
                                                        LocalDate from, LocalDate to) {
        List<CommissionTransaction> candidates = transactionRepository
                .findAllByWorkspaceIdAndNetworkAccountIdAndCurrencyAndStatusInOrderByMetricDateAscEntrySeqAsc(
                        workspaceId, networkAccountId, currency,
                        List.of(CommissionEntryStatus.APPROVED, CommissionEntryStatus.POSTED));
        Set<UUID> activeElsewhere = new HashSet<>();
        for (SettlementItem item : itemRepository.findAllByWorkspaceIdAndStatus(workspaceId, SettlementItemStatus.ACTIVE)) {
            activeElsewhere.add(item.getEntryId());
        }
        List<CommissionTransaction> result = new ArrayList<>();
        for (CommissionTransaction entry : candidates) {
            if (entry.getMetricDate().isBefore(from) || entry.getMetricDate().isAfter(to)) {
                continue;
            }
            if (activeElsewhere.contains(entry.getId())) {
                continue;
            }
            result.add(entry);
        }
        return result;
    }

    private static SettlementItem newItem(UUID workspaceId, UUID settlementId, CommissionTransaction entry, Instant now) {
        SettlementItem item = new SettlementItem();
        item.setId(UUID.randomUUID());
        item.setWorkspaceId(workspaceId);
        item.setSettlementId(settlementId);
        item.setEntryId(entry.getId());
        item.setAmountSnapshot(entry.getAmount());
        item.setCurrency(entry.getCurrency());
        item.setMetricDate(entry.getMetricDate());
        item.setStatus(SettlementItemStatus.ACTIVE);
        item.setEffectiveAt(now);
        item.setRecordedAt(now);
        item.setCreatedAt(now);
        return item;
    }

    private void transition(UUID workspaceId, UUID actorUserId, Settlement settlement, SettlementStatus to,
                            Instant now, String reason) {
        SettlementStatus from = settlement.getStatus();
        settlement.setStatus(to);
        settlement.setUpdatedAt(now);
        settlementRepository.saveAndFlush(settlement);
        SettlementStatusHistory history = new SettlementStatusHistory();
        history.setId(UUID.randomUUID());
        history.setSettlementId(settlement.getId());
        history.setWorkspaceId(workspaceId);
        history.setFromStatus(from.name());
        history.setToStatus(to.name());
        history.setReason(reason);
        history.setActorUserId(actorUserId);
        history.setOccurredAt(now);
        history.setEffectiveAt(now);
        history.setRecordedAt(now);
        history.setCreatedAt(now);
        historyRepository.saveAndFlush(history);
    }

    private void audit(UUID actorUserId, UUID workspaceId, String action, Settlement settlement,
                       String fromStatus, String toStatus) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("networkAccountId", settlement.getNetworkAccountId().toString());
        metadata.put("currency", settlement.getCurrency());
        metadata.put("periodStart", settlement.getPeriodStart().toString());
        metadata.put("periodEnd", settlement.getPeriodEnd().toString());
        metadata.put("expectedAmount", settlement.getExpectedAmount().stripTrailingZeros().toPlainString());
        metadata.put("transactionCount", settlement.getTransactionCount());
        metadata.put("paidAmount", settlement.getPaidAmount().stripTrailingZeros().toPlainString());
        metadata.put("fromStatus", fromStatus == null ? "NONE" : fromStatus);
        metadata.put("toStatus", toStatus);
        auditLogService.recordSuccess(actorUserId, workspaceId, action, "SETTLEMENT",
                settlement.getId().toString(), metadata);
    }

    private static BigDecimal sum(List<CommissionTransaction> entries) {
        BigDecimal total = BigDecimal.ZERO;
        for (CommissionTransaction entry : entries) {
            total = total.add(entry.getAmount());
        }
        return total;
    }

    private void lock(UUID workspaceId) {
        workspaceLookup.lockForUpdate(workspaceId).orElseThrow(WorkspaceAccessDeniedException::new);
    }

    private SettlementDetail detail(UUID workspaceId, Settlement settlement) {
        return SettlementDetail.from(settlement,
                itemRepository.findAllBySettlementId(settlement.getId()),
                payoutRepository.findAllByWorkspaceIdAndSettlementIdOrderByPaidAtDesc(workspaceId, settlement.getId()));
    }
}
