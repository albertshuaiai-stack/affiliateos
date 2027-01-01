package com.affiliateos.backend.commission.application;

import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.commission.application.CommissionViews.AdjustmentView;
import com.affiliateos.backend.commission.application.CommissionViews.EstimateView;
import com.affiliateos.backend.commission.application.CommissionViews.FactView;
import com.affiliateos.backend.commission.application.CommissionViews.ObservationView;
import com.affiliateos.backend.commission.application.CommissionViews.PayoutView;
import com.affiliateos.backend.commission.application.CommissionViews.ReconciliationRecordView;
import com.affiliateos.backend.commission.application.CommissionViews.SettlementDetail;
import com.affiliateos.backend.commission.application.CommissionViews.SettlementSummary;
import com.affiliateos.backend.commission.application.CommissionViews.TransactionDetail;
import com.affiliateos.backend.commission.application.CommissionViews.TransactionSummary;
import com.affiliateos.backend.commission.domain.CommissionAdjustmentKind;
import com.affiliateos.backend.commission.domain.CommissionAdjustmentStatus;
import com.affiliateos.backend.commission.domain.CommissionCurrentStatus;
import com.affiliateos.backend.commission.domain.CommissionEntryStatus;
import com.affiliateos.backend.commission.domain.CommissionEntryType;
import com.affiliateos.backend.commission.domain.CommissionEstimateStatus;
import com.affiliateos.backend.commission.domain.CommissionReconRecordStatus;
import com.affiliateos.backend.commission.domain.CommissionReconScope;
import com.affiliateos.backend.commission.domain.PayoutStatus;
import com.affiliateos.backend.commission.domain.SettlementStatus;
import com.affiliateos.backend.commission.infrastructure.CommissionAdjustmentRepository;
import com.affiliateos.backend.commission.infrastructure.CommissionCurrentStateRepository;
import com.affiliateos.backend.commission.infrastructure.CommissionEstimateRepository;
import com.affiliateos.backend.commission.infrastructure.CommissionPlatformObservationRepository;
import com.affiliateos.backend.commission.infrastructure.CommissionReconciliationRecordRepository;
import com.affiliateos.backend.commission.infrastructure.CommissionTransactionRepository;
import com.affiliateos.backend.commission.infrastructure.PayoutRecordRepository;
import com.affiliateos.backend.commission.infrastructure.SettlementItemRepository;
import com.affiliateos.backend.commission.infrastructure.SettlementRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/** 4.7 read queries (commission:read). Workspace-scoped rows are filtered/sorted/paginated in memory (Phase A). */
@Service
public class CommissionQueryService {

    private static final String PERM_READ = CommissionAdjustmentService.PERM_READ;

    private final CommissionTransactionRepository transactionRepository;
    private final CommissionPlatformObservationRepository observationRepository;
    private final CommissionCurrentStateRepository stateRepository;
    private final CommissionEstimateRepository estimateRepository;
    private final CommissionAdjustmentRepository adjustmentRepository;
    private final SettlementRepository settlementRepository;
    private final SettlementItemRepository itemRepository;
    private final PayoutRecordRepository payoutRepository;
    private final CommissionReconciliationRecordRepository reconciliationRepository;
    private final WorkspaceAuthorizationService authorizationService;

    public CommissionQueryService(
            CommissionTransactionRepository transactionRepository,
            CommissionPlatformObservationRepository observationRepository,
            CommissionCurrentStateRepository stateRepository,
            CommissionEstimateRepository estimateRepository,
            CommissionAdjustmentRepository adjustmentRepository,
            SettlementRepository settlementRepository,
            SettlementItemRepository itemRepository,
            PayoutRecordRepository payoutRepository,
            CommissionReconciliationRecordRepository reconciliationRepository,
            WorkspaceAuthorizationService authorizationService
    ) {
        this.transactionRepository = transactionRepository;
        this.observationRepository = observationRepository;
        this.stateRepository = stateRepository;
        this.estimateRepository = estimateRepository;
        this.adjustmentRepository = adjustmentRepository;
        this.settlementRepository = settlementRepository;
        this.itemRepository = itemRepository;
        this.payoutRepository = payoutRepository;
        this.reconciliationRepository = reconciliationRepository;
        this.authorizationService = authorizationService;
    }

    @Transactional(readOnly = true)
    public CommissionPage<TransactionSummary> listTransactions(UUID ws, UUID actor, String entryType, UUID conversionId,
            UUID offerId, UUID campaignId, UUID networkAccountId, String currency, String status, UUID settlementId,
            LocalDate dateFrom, LocalDate dateTo, int page, int size) {
        requireRead(ws, actor);
        CommissionEntryType type = parse(CommissionEntryType.class, entryType, "entryType");
        CommissionEntryStatus st = parse(CommissionEntryStatus.class, status, "status");
        String cur = currency(currency);
        Set<UUID> inSettlement = settlementId == null ? null : settlementEntries(ws, settlementId);
        List<TransactionSummary> rows = transactionRepository
                .findAllByWorkspaceIdOrderByMetricDateDescOccurredAtDescEntrySeqDesc(ws).stream()
                .filter(t -> type == null || t.getEntryType() == type)
                .filter(t -> st == null || t.getStatus() == st)
                .filter(t -> conversionId == null || conversionId.equals(t.getConversionId()))
                .filter(t -> offerId == null || offerId.equals(t.getOfferId()))
                .filter(t -> campaignId == null || campaignId.equals(t.getCampaignId()))
                .filter(t -> networkAccountId == null || networkAccountId.equals(t.getNetworkAccountId()))
                .filter(t -> cur == null || cur.equals(t.getCurrency()))
                .filter(t -> inSettlement == null || inSettlement.contains(t.getId()))
                .filter(t -> dateFrom == null || !t.getMetricDate().isBefore(dateFrom))
                .filter(t -> dateTo == null || !t.getMetricDate().isAfter(dateTo))
                .map(TransactionSummary::from).toList();
        return page(rows, page, size);
    }

    @Transactional(readOnly = true)
    public TransactionDetail getTransaction(UUID ws, UUID actor, UUID entryId) {
        requireRead(ws, actor);
        return transactionRepository.findByIdAndWorkspaceId(entryId, ws)
                .map(TransactionDetail::from).orElseThrow(CommissionTransactionNotFoundException::new);
    }

    @Transactional(readOnly = true)
    public CommissionPage<FactView> listFacts(UUID ws, UUID actor, String status, UUID conversionId, UUID offerId,
            UUID campaignId, UUID networkAccountId, String currency, LocalDate dateFrom, LocalDate dateTo,
            int page, int size) {
        requireRead(ws, actor);
        CommissionCurrentStatus st = parse(CommissionCurrentStatus.class, status, "status");
        String cur = currency(currency);
        List<FactView> rows = stateRepository.findAllByWorkspaceIdOrderByUpdatedAtAsc(ws).stream()
                .filter(s -> st == null || s.getStatus() == st)
                .filter(s -> conversionId == null || conversionId.equals(s.getConversionId()))
                .filter(s -> offerId == null || offerId.equals(s.getOfferId()))
                .filter(s -> campaignId == null || campaignId.equals(s.getCampaignId()))
                .filter(s -> networkAccountId == null || networkAccountId.equals(s.getNetworkAccountId()))
                .filter(s -> cur == null || cur.equals(s.getCurrency()))
                .filter(s -> dateFrom == null || !s.getMetricDate().isBefore(dateFrom))
                .filter(s -> dateTo == null || !s.getMetricDate().isAfter(dateTo))
                .map(FactView::from).toList();
        return page(rows, page, size);
    }

    @Transactional(readOnly = true)
    public FactView getFact(UUID ws, UUID actor, UUID conversionId) {
        requireRead(ws, actor);
        return stateRepository.findByWorkspaceIdAndConversionId(ws, conversionId)
                .map(FactView::from).orElseThrow(CommissionFactNotFoundException::new);
    }

    @Transactional(readOnly = true)
    public CommissionPage<ObservationView> listObservations(UUID ws, UUID actor, UUID conversionId,
            LocalDate dateFrom, LocalDate dateTo, int page, int size) {
        requireRead(ws, actor);
        List<ObservationView> rows = observationRepository.findAllByWorkspaceIdOrderByCreatedAtAsc(ws).stream()
                .filter(o -> conversionId == null || conversionId.equals(o.getConversionId()))
                .filter(o -> dateFrom == null || !o.getMetricDate().isBefore(dateFrom))
                .filter(o -> dateTo == null || !o.getMetricDate().isAfter(dateTo))
                .map(ObservationView::from).toList();
        return page(rows, page, size);
    }

    @Transactional(readOnly = true)
    public CommissionPage<EstimateView> listEstimates(UUID ws, UUID actor, UUID conversionId, UUID offerId,
            String status, String currency, int page, int size) {
        requireRead(ws, actor);
        CommissionEstimateStatus st = parse(CommissionEstimateStatus.class, status, "status");
        String cur = currency(currency);
        List<EstimateView> rows = estimateRepository.findAllByWorkspaceIdOrderByMetricDateDescCreatedAtDesc(ws).stream()
                .filter(e -> conversionId == null || conversionId.equals(e.getConversionId()))
                .filter(e -> offerId == null || offerId.equals(e.getOfferId()))
                .filter(e -> st == null || e.getStatus() == st)
                .filter(e -> cur == null || cur.equals(e.getCurrency()))
                .map(EstimateView::from).toList();
        return page(rows, page, size);
    }

    @Transactional(readOnly = true)
    public CommissionPage<AdjustmentView> listAdjustments(UUID ws, UUID actor, String status, String kind,
            UUID conversionId, int page, int size) {
        requireRead(ws, actor);
        CommissionAdjustmentStatus st = parse(CommissionAdjustmentStatus.class, status, "status");
        CommissionAdjustmentKind kd = parse(CommissionAdjustmentKind.class, kind, "kind");
        List<AdjustmentView> rows = adjustmentRepository.findAllByWorkspaceIdOrderByRequestedAtDesc(ws).stream()
                .filter(a -> st == null || a.getStatus() == st)
                .filter(a -> kd == null || a.getKind() == kd)
                .filter(a -> conversionId == null || conversionId.equals(a.getConversionId()))
                .map(AdjustmentView::from).toList();
        return page(rows, page, size);
    }

    @Transactional(readOnly = true)
    public CommissionPage<SettlementSummary> listSettlements(UUID ws, UUID actor, String status,
            UUID networkAccountId, String currency, LocalDate periodFrom, LocalDate periodTo, int page, int size) {
        requireRead(ws, actor);
        SettlementStatus st = parse(SettlementStatus.class, status, "status");
        String cur = currency(currency);
        List<SettlementSummary> rows = settlementRepository.findAllByWorkspaceIdOrderByPeriodStartDesc(ws).stream()
                .filter(s -> st == null || s.getStatus() == st)
                .filter(s -> networkAccountId == null || networkAccountId.equals(s.getNetworkAccountId()))
                .filter(s -> cur == null || cur.equals(s.getCurrency()))
                .filter(s -> periodFrom == null || !s.getPeriodStart().isBefore(periodFrom))
                .filter(s -> periodTo == null || !s.getPeriodEnd().isAfter(periodTo))
                .map(SettlementSummary::from).toList();
        return page(rows, page, size);
    }

    @Transactional(readOnly = true)
    public SettlementDetail getSettlement(UUID ws, UUID actor, UUID settlementId) {
        requireRead(ws, actor);
        var settlement = settlementRepository.findByIdAndWorkspaceId(settlementId, ws)
                .orElseThrow(SettlementNotFoundException::new);
        return SettlementDetail.from(settlement, itemRepository.findAllBySettlementId(settlementId),
                payoutRepository.findAllByWorkspaceIdAndSettlementIdOrderByPaidAtDesc(ws, settlementId));
    }

    @Transactional(readOnly = true)
    public CommissionPage<PayoutView> listPayouts(UUID ws, UUID actor, UUID settlementId, UUID networkAccountId,
            String status, LocalDate paidFrom, LocalDate paidTo, int page, int size) {
        requireRead(ws, actor);
        PayoutStatus st = parse(PayoutStatus.class, status, "status");
        List<PayoutView> rows = payoutRepository.findAllByWorkspaceIdOrderByPaidAtDesc(ws).stream()
                .filter(p -> settlementId == null || settlementId.equals(p.getSettlementId()))
                .filter(p -> networkAccountId == null || networkAccountId.equals(p.getNetworkAccountId()))
                .filter(p -> st == null || p.getStatus() == st)
                .filter(p -> paidFrom == null || !utcDate(p.getPaidAt()).isBefore(paidFrom))
                .filter(p -> paidTo == null || !utcDate(p.getPaidAt()).isAfter(paidTo))
                .map(PayoutView::from).toList();
        return page(rows, page, size);
    }

    @Transactional(readOnly = true)
    public PayoutView getPayout(UUID ws, UUID actor, UUID payoutId) {
        requireRead(ws, actor);
        return payoutRepository.findByIdAndWorkspaceId(payoutId, ws)
                .map(PayoutView::from).orElseThrow(PayoutNotFoundException::new);
    }

    @Transactional(readOnly = true)
    public CommissionPage<ReconciliationRecordView> listReconciliations(UUID ws, UUID actor, String status,
            UUID networkAccountId, String currency, UUID settlementId, String comparisonScope,
            LocalDate periodFrom, LocalDate periodTo, int page, int size) {
        requireRead(ws, actor);
        CommissionReconRecordStatus st = parse(CommissionReconRecordStatus.class, status, "status");
        CommissionReconScope scope = parse(CommissionReconScope.class, comparisonScope, "comparisonScope");
        String cur = currency(currency);
        List<ReconciliationRecordView> rows = reconciliationRepository
                .findAllByWorkspaceIdOrderByPeriodStartDescAsOfDesc(ws).stream()
                .filter(r -> st == null || r.getStatus() == st)
                .filter(r -> networkAccountId == null || networkAccountId.equals(r.getNetworkAccountId()))
                .filter(r -> cur == null || cur.equals(r.getCurrency()))
                .filter(r -> settlementId == null || settlementId.equals(r.getSettlementId()))
                .filter(r -> scope == null || r.getComparisonScope() == scope)
                .filter(r -> periodFrom == null || !r.getPeriodStart().isBefore(periodFrom))
                .filter(r -> periodTo == null || !r.getPeriodEnd().isAfter(periodTo))
                .map(ReconciliationRecordView::from).toList();
        return page(rows, page, size);
    }

    @Transactional(readOnly = true)
    public ReconciliationRecordView getReconciliation(UUID ws, UUID actor, UUID recordId) {
        requireRead(ws, actor);
        return reconciliationRepository.findByIdAndWorkspaceId(recordId, ws)
                .map(ReconciliationRecordView::from).orElseThrow(CommissionReconciliationNotFoundException::new);
    }

    private Set<UUID> settlementEntries(UUID ws, UUID settlementId) {
        Set<UUID> entries = new HashSet<>();
        for (var item : itemRepository.findAllBySettlementId(settlementId)) {
            if (ws.equals(item.getWorkspaceId())) {
                entries.add(item.getEntryId());
            }
        }
        return entries;
    }

    private void requireRead(UUID ws, UUID actor) {
        authorizationService.requirePermission(actor, ws, PERM_READ);
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String raw, String field) {
        String value = raw == null || raw.isBlank() ? null : raw.trim().toUpperCase(Locale.ROOT);
        if (value == null) {
            return null;
        }
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException exception) {
            throw new CommissionValidationException(field + " is invalid.");
        }
    }

    private static String currency(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim().toUpperCase(Locale.ROOT);
        if (!value.matches("^[A-Z]{3}$")) {
            throw new CommissionValidationException("currency must be an ISO-4217 code.");
        }
        return value;
    }

    private static LocalDate utcDate(Instant instant) {
        return instant == null ? null : instant.atZone(ZoneOffset.UTC).toLocalDate();
    }

    private static <T> CommissionPage<T> page(List<T> rows, int page, int size) {
        if (page < 0) {
            throw new CommissionValidationException("page must be >= 0.");
        }
        if (size < 1 || size > 100) {
            throw new CommissionValidationException("size must be between 1 and 100.");
        }
        long total = rows.size();
        int pages = total == 0 ? 0 : (int) ((total + size - 1) / size);
        int from = (int) Math.min((long) page * size, total);
        int to = (int) Math.min((long) from + size, total);
        return new CommissionPage<>(rows.subList(from, to), page, size, total, pages);
    }
}
