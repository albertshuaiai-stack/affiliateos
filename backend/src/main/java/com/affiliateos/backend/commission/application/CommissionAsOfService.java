package com.affiliateos.backend.commission.application;

import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.commission.application.CommissionViews.AsOfCurrency;
import com.affiliateos.backend.commission.application.CommissionViews.AsOfReport;
import com.affiliateos.backend.commission.domain.CommissionEntryStatus;
import com.affiliateos.backend.commission.domain.CommissionEntryType;
import com.affiliateos.backend.commission.domain.CommissionTransaction;
import com.affiliateos.backend.commission.domain.PayoutRecord;
import com.affiliateos.backend.commission.domain.PayoutStatusHistory;
import com.affiliateos.backend.commission.domain.Settlement;
import com.affiliateos.backend.commission.domain.SettlementItem;
import com.affiliateos.backend.commission.domain.SettlementItemStatus;
import com.affiliateos.backend.commission.domain.SettlementStatusHistory;
import com.affiliateos.backend.commission.infrastructure.CommissionTransactionRepository;
import com.affiliateos.backend.commission.infrastructure.PayoutRecordRepository;
import com.affiliateos.backend.commission.infrastructure.PayoutStatusHistoryRepository;
import com.affiliateos.backend.commission.infrastructure.SettlementItemRepository;
import com.affiliateos.backend.commission.infrastructure.SettlementRepository;
import com.affiliateos.backend.commission.infrastructure.SettlementStatusHistoryRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 4.7.3c as-of report (R3-02 dual time): only facts with recorded_at <= asOf are visible; effective
 * business time (effective_at/occurred_at/metric_date) is used for dates, never for visibility.
 * Settlement/payout status at asOf is replayed from their status histories (recorded_at <= asOf).
 */
@Service
public class CommissionAsOfService {

    private final CommissionTransactionRepository transactionRepository;
    private final SettlementRepository settlementRepository;
    private final SettlementItemRepository itemRepository;
    private final SettlementStatusHistoryRepository settlementHistoryRepository;
    private final PayoutRecordRepository payoutRepository;
    private final PayoutStatusHistoryRepository payoutHistoryRepository;
    private final WorkspaceAuthorizationService authorizationService;
    private final Clock clock;

    public CommissionAsOfService(CommissionTransactionRepository transactionRepository,
            SettlementRepository settlementRepository, SettlementItemRepository itemRepository,
            SettlementStatusHistoryRepository settlementHistoryRepository, PayoutRecordRepository payoutRepository,
            PayoutStatusHistoryRepository payoutHistoryRepository, WorkspaceAuthorizationService authorizationService,
            Clock clock) {
        this.transactionRepository = transactionRepository;
        this.settlementRepository = settlementRepository;
        this.itemRepository = itemRepository;
        this.settlementHistoryRepository = settlementHistoryRepository;
        this.payoutRepository = payoutRepository;
        this.payoutHistoryRepository = payoutHistoryRepository;
        this.authorizationService = authorizationService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public AsOfReport asOf(UUID workspaceId, UUID actorUserId, Instant asOf, LocalDate dateFrom, LocalDate dateTo,
                           String rawCurrency, UUID offerId, UUID networkAccountId) {
        if (asOf == null) {
            throw new CommissionValidationException("asOf is required.");
        }
        if (asOf.isAfter(clock.instant().plusSeconds(300))) {
            throw new AsOfOutOfRangeException();
        }
        if (dateFrom != null && dateTo != null) {
            if (dateFrom.isAfter(dateTo)) {
                throw new CommissionValidationException("dateFrom must not be after dateTo.");
            }
            if (ChronoUnit.DAYS.between(dateFrom, dateTo) > 366) {
                throw new CommissionValidationException("window must be at most 366 days.");
            }
            if (asOf.isBefore(dateTo.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant())) {
                throw new AsOfOutOfRangeException();
            }
        }
        String currency = rawCurrency == null || rawCurrency.isBlank()
                ? null : rawCurrency.trim().toUpperCase(Locale.ROOT);
        if (currency != null && !currency.matches("^[A-Z]{3}$")) {
            throw new CommissionValidationException("currency must be an ISO-4217 code.");
        }
        authorizationService.requirePermission(actorUserId, workspaceId, CommissionAdjustmentService.PERM_READ);

        List<CommissionTransaction> entries = new ArrayList<>();
        for (CommissionTransaction t : transactionRepository
                .findAllByWorkspaceIdOrderByMetricDateDescOccurredAtDescEntrySeqDesc(workspaceId)) {
            if (t.getRecordedAt().isAfter(asOf)) {
                continue;
            }
            if (dateFrom != null && t.getMetricDate().isBefore(dateFrom)) {
                continue;
            }
            if (dateTo != null && t.getMetricDate().isAfter(dateTo)) {
                continue;
            }
            if (offerId != null && !offerId.equals(t.getOfferId())) {
                continue;
            }
            if (networkAccountId != null && !networkAccountId.equals(t.getNetworkAccountId())) {
                continue;
            }
            if (currency != null && !currency.equals(t.getCurrency())) {
                continue;
            }
            entries.add(t);
        }
        Map<String, BigDecimal[]> ledger = new LinkedHashMap<>();
        for (CommissionTransaction t : entries) {
            BigDecimal[] acc = ledger.computeIfAbsent(t.getCurrency(), k -> zeros());
            if (t.getEntryType() == CommissionEntryType.PLATFORM_COMMISSION && t.getStatus() == CommissionEntryStatus.APPROVED) {
                acc[0] = acc[0].add(t.getAmount());
            } else if (t.getEntryType() == CommissionEntryType.PLATFORM_COMMISSION && t.getStatus() == CommissionEntryStatus.PENDING) {
                acc[3] = acc[3].add(t.getAmount());
            } else if (t.getEntryType() == CommissionEntryType.REVERSAL && t.getStatus() == CommissionEntryStatus.POSTED) {
                acc[1] = acc[1].add(t.getAmount().negate());
            } else if (t.getEntryType() == CommissionEntryType.ADJUSTMENT && t.getStatus() == CommissionEntryStatus.POSTED) {
                acc[2] = acc[2].add(t.getAmount());
            }
        }
        Map<String, BigDecimal> settled = new LinkedHashMap<>();
        for (Settlement s : settlementRepository.findAllByWorkspaceIdOrderByPeriodStartDesc(workspaceId)) {
            if (s.getRecordedAt().isAfter(asOf)) {
                continue;
            }
            if (networkAccountId != null && !networkAccountId.equals(s.getNetworkAccountId())) {
                continue;
            }
            if (currency != null && !currency.equals(s.getCurrency())) {
                continue;
            }
            if (dateFrom != null && s.getPeriodStart().isBefore(dateFrom)) {
                continue;
            }
            if (dateTo != null && s.getPeriodEnd().isAfter(dateTo)) {
                continue;
            }
            String statusAsOf = settlementStatusAsOf(workspaceId, s, asOf);
            if (!"OPEN".equals(statusAsOf) && !"PARTIALLY_PAID".equals(statusAsOf)
                    && !"PAID".equals(statusAsOf) && !"CLOSED".equals(statusAsOf)) {
                continue;
            }
            BigDecimal total = BigDecimal.ZERO;
            for (SettlementItem item : itemRepository.findAllBySettlementId(s.getId())) {
                if (item.getRecordedAt().isAfter(asOf) || item.getStatus() != SettlementItemStatus.ACTIVE) {
                    continue;
                }
                total = total.add(item.getAmountSnapshot());
            }
            settled.merge(s.getCurrency(), total, BigDecimal::add);
        }
        Map<String, BigDecimal> received = new LinkedHashMap<>();
        for (PayoutRecord p : payoutRepository.findAllByWorkspaceIdOrderByPaidAtDesc(workspaceId)) {
            if (p.getRecordedAt().isAfter(asOf)) {
                continue;
            }
            if (currency != null && !currency.equals(p.getCurrency())) {
                continue;
            }
            if (networkAccountId != null && !networkAccountId.equals(p.getNetworkAccountId())) {
                continue;
            }
            LocalDate paidDate = p.getPaidAt().atZone(ZoneOffset.UTC).toLocalDate();
            if (dateFrom != null && paidDate.isBefore(dateFrom)) {
                continue;
            }
            if (dateTo != null && paidDate.isAfter(dateTo)) {
                continue;
            }
            if (!"RECORDED".equals(payoutStatusAsOf(workspaceId, p, asOf))) {
                continue;
            }
            received.merge(p.getCurrency(), p.getAmount(), BigDecimal::add);
        }
        Set<String> currencies = new LinkedHashSet<>();
        if (currency != null) {
            currencies.add(currency);
        } else {
            currencies.addAll(ledger.keySet());
            currencies.addAll(settled.keySet());
            currencies.addAll(received.keySet());
        }
        List<AsOfCurrency> rows = new ArrayList<>();
        for (String cur : currencies.stream().sorted().toList()) {
            BigDecimal[] acc = ledger.getOrDefault(cur, zeros());
            BigDecimal approved = acc[0];
            BigDecimal reversed = acc[1];
            BigDecimal adjustments = acc[2];
            BigDecimal pending = acc[3];
            BigDecimal net = approved.subtract(reversed).add(adjustments);
            rows.add(new AsOfCurrency(cur, CommissionViews.money(approved), CommissionViews.money(reversed),
                    CommissionViews.money(adjustments), CommissionViews.money(net),
                    CommissionViews.money(settled.getOrDefault(cur, BigDecimal.ZERO)),
                    CommissionViews.money(received.getOrDefault(cur, BigDecimal.ZERO)),
                    CommissionViews.money(pending)));
        }
        return new AsOfReport(asOf, dateFrom, dateTo, "v2", rows);
    }

    private String settlementStatusAsOf(UUID workspaceId, Settlement settlement, Instant asOf) {
        String status = settlement.getStatus().name();
        for (SettlementStatusHistory h : settlementHistoryRepository
                .findAllByWorkspaceIdAndSettlementIdOrderByCreatedAtAsc(workspaceId, settlement.getId())) {
            if (h.getRecordedAt().isAfter(asOf)) {
                continue;
            }
            status = h.getToStatus();
        }
        return status;
    }

    private String payoutStatusAsOf(UUID workspaceId, PayoutRecord payout, Instant asOf) {
        String status = payout.getStatus().name();
        for (PayoutStatusHistory h : payoutHistoryRepository
                .findAllByWorkspaceIdAndPayoutIdOrderByCreatedAtAsc(workspaceId, payout.getId())) {
            if (h.getRecordedAt().isAfter(asOf)) {
                continue;
            }
            status = h.getToStatus();
        }
        return status;
    }

    private static BigDecimal[] zeros() {
        return new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO};
    }
}
