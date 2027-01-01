package com.affiliateos.backend.commission.application;

import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.commission.application.CommissionViews.SummaryCurrency;
import com.affiliateos.backend.commission.application.CommissionViews.SummaryReport;
import com.affiliateos.backend.commission.domain.CommissionEntryStatus;
import com.affiliateos.backend.commission.domain.CommissionEntryType;
import com.affiliateos.backend.commission.domain.CommissionTransaction;
import com.affiliateos.backend.commission.domain.PayoutRecord;
import com.affiliateos.backend.commission.domain.PayoutStatus;
import com.affiliateos.backend.commission.domain.Settlement;
import com.affiliateos.backend.commission.domain.SettlementStatus;
import com.affiliateos.backend.commission.infrastructure.CommissionTransactionRepository;
import com.affiliateos.backend.commission.infrastructure.PayoutRecordRepository;
import com.affiliateos.backend.commission.infrastructure.SettlementRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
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

/** 4.7 commission-summary: per-currency ledger/settlement/payout aggregates for a metric_date window. */
@Service
public class CommissionSummaryService {

    private final CommissionTransactionRepository transactionRepository;
    private final SettlementRepository settlementRepository;
    private final PayoutRecordRepository payoutRepository;
    private final WorkspaceAuthorizationService authorizationService;

    public CommissionSummaryService(CommissionTransactionRepository transactionRepository,
            SettlementRepository settlementRepository, PayoutRecordRepository payoutRepository,
            WorkspaceAuthorizationService authorizationService) {
        this.transactionRepository = transactionRepository;
        this.settlementRepository = settlementRepository;
        this.payoutRepository = payoutRepository;
        this.authorizationService = authorizationService;
    }

    @Transactional(readOnly = true)
    public SummaryReport summary(UUID workspaceId, UUID actorUserId, LocalDate dateFrom, LocalDate dateTo,
                                 String rawCurrency, UUID offerId, UUID networkAccountId) {
        if (dateFrom == null || dateTo == null || dateFrom.isAfter(dateTo)) {
            throw new CommissionValidationException("dateFrom and dateTo are required in order.");
        }
        if (ChronoUnit.DAYS.between(dateFrom, dateTo) > 366) {
            throw new CommissionValidationException("window must be at most 366 days.");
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
            if (t.getMetricDate().isBefore(dateFrom) || t.getMetricDate().isAfter(dateTo)) {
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
        List<Settlement> settlements = new ArrayList<>();
        for (Settlement s : settlementRepository.findAllByWorkspaceIdOrderByPeriodStartDesc(workspaceId)) {
            if (s.getStatus() == SettlementStatus.VOIDED) {
                continue;
            }
            if (s.getPeriodStart().isBefore(dateFrom) || s.getPeriodEnd().isAfter(dateTo)) {
                continue;
            }
            if (networkAccountId != null && !networkAccountId.equals(s.getNetworkAccountId())) {
                continue;
            }
            if (currency != null && !currency.equals(s.getCurrency())) {
                continue;
            }
            settlements.add(s);
        }
        List<PayoutRecord> payouts = new ArrayList<>();
        for (PayoutRecord p : payoutRepository.findAllByWorkspaceIdOrderByPaidAtDesc(workspaceId)) {
            if (p.getStatus() != PayoutStatus.RECORDED) {
                continue;
            }
            LocalDate paidDate = p.getPaidAt().atZone(ZoneOffset.UTC).toLocalDate();
            if (paidDate.isBefore(dateFrom) || paidDate.isAfter(dateTo)) {
                continue;
            }
            if (networkAccountId != null && !networkAccountId.equals(p.getNetworkAccountId())) {
                continue;
            }
            if (currency != null && !currency.equals(p.getCurrency())) {
                continue;
            }
            payouts.add(p);
        }
        Set<String> currencies = new LinkedHashSet<>();
        if (currency != null) {
            currencies.add(currency);
        } else {
            entries.forEach(t -> currencies.add(t.getCurrency()));
            settlements.forEach(s -> currencies.add(s.getCurrency()));
            payouts.forEach(p -> currencies.add(p.getCurrency()));
        }
        List<SummaryCurrency> rows = new ArrayList<>();
        for (String cur : currencies.stream().sorted().toList()) {
            Map<CommissionEntryStatus, long[]> counts = new LinkedHashMap<>();
            Map<CommissionEntryStatus, BigDecimal> amounts = new LinkedHashMap<>();
            BigDecimal approved = BigDecimal.ZERO;
            BigDecimal reversed = BigDecimal.ZERO;
            BigDecimal approvedAdjustments = BigDecimal.ZERO;
            for (CommissionTransaction t : entries) {
                if (!cur.equals(t.getCurrency())) {
                    continue;
                }
                long[] c = counts.computeIfAbsent(t.getStatus(), k -> new long[1]);
                c[0]++;
                amounts.merge(t.getStatus(), t.getAmount(), BigDecimal::add);
                if (t.getEntryType() == CommissionEntryType.PLATFORM_COMMISSION && t.getStatus() == CommissionEntryStatus.APPROVED) {
                    approved = approved.add(t.getAmount());
                } else if (t.getEntryType() == CommissionEntryType.REVERSAL && t.getStatus() == CommissionEntryStatus.POSTED) {
                    reversed = reversed.add(t.getAmount().negate());
                } else if (t.getEntryType() == CommissionEntryType.ADJUSTMENT && t.getStatus() == CommissionEntryStatus.POSTED) {
                    approvedAdjustments = approvedAdjustments.add(t.getAmount());
                }
            }
            Map<String, Object> countMap = new LinkedHashMap<>();
            for (CommissionEntryStatus status : counts.keySet()) {
                Map<String, Object> one = new LinkedHashMap<>();
                one.put("count", counts.get(status)[0]);
                one.put("amount", CommissionViews.money(amounts.get(status)));
                countMap.put(status.name(), one);
            }
            BigDecimal net = approved.subtract(reversed).add(approvedAdjustments);
            BigDecimal settled = BigDecimal.ZERO;
            for (Settlement s : settlements) {
                if (cur.equals(s.getCurrency())) {
                    settled = settled.add(s.getExpectedAmount());
                }
            }
            BigDecimal received = BigDecimal.ZERO;
            for (PayoutRecord p : payouts) {
                if (cur.equals(p.getCurrency())) {
                    received = received.add(p.getAmount());
                }
            }
            rows.add(new SummaryCurrency(cur, countMap, CommissionViews.money(approved), CommissionViews.money(reversed),
                    CommissionViews.money(approvedAdjustments), CommissionViews.money(net),
                    CommissionViews.money(settled), CommissionViews.money(received)));
        }
        return new SummaryReport(dateFrom, dateTo, "v2", rows);
    }
}
