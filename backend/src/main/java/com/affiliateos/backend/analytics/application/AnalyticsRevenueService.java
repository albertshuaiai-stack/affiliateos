package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.domain.DailyMetric;
import com.affiliateos.backend.analytics.domain.ReportingSettings;
import com.affiliateos.backend.analytics.domain.RevenueMetric;
import com.affiliateos.backend.analytics.infrastructure.DailyMetricRepository;
import com.affiliateos.backend.analytics.infrastructure.RevenueMetricRepository;
import com.affiliateos.backend.analytics.infrastructure.ReportingSettingsRepository;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

/**
 * 4.10.3 revenue read (design §5.1 GET /analytics/revenue): analytics:read
 * only (OWNER/ADMIN); groupBy day|offer|network|status (default day);
 * dateFrom/dateTo both or neither (default last 30 days, max 366 days);
 * optional currency / status filters (whitelists); forecast=true adds the
 * RUN_RATE estimate (month-to-date approved commission in the display
 * timezone's current month + 7-day average x remaining days; never across
 * currencies: without a currency filter it is only computed when the month
 * has exactly one approved currency, otherwise reason MULTI_CURRENCY; no
 * approved rows in the month -> reason NO_APPROVED_DATA). Amounts are the
 * original commission currency (revenue_metrics, from 4.7 commission_facts;
 * no FX conversion, rows/totals are per currency and never summed across
 * currencies) as 6-digit HALF_UP strings. All responses no-store.
 */
@Service
public class AnalyticsRevenueService {

    public static final int DEFAULT_RANGE_DAYS = 30;
    public static final int MAX_RANGE_DAYS = 366;
    public static final String FORMULA_VERSION = RevenueAggregator.FORMULA_VERSION;
    public static final String FORECAST_METHOD = "RUN_RATE";
    public static final String FORECAST_DISCLAIMER =
            "提示性预估（RUN_RATE），非账务口径，不是净利润；按本月已批准佣金与近 7 日日均推算。";
    public static final String NOTE =
            "佣金收入按原币汇总（不折算、不跨币种合计），来自 4.7 commission_facts 当前态；非利润口径。";
    public static final String TIMEZONE_NOTE = "metric_date 为佣金事实归日（源本地日口径）；金额原币不折算。";

    private static final List<String> GROUP_BY_WHITELIST = List.of("day", "offer", "network", "status");
    private static final List<String> STATUS_WHITELIST = List.of("PENDING", "APPROVED", "REJECTED", "REVERSED");
    private static final int FORECAST_AVG_DAYS = 7;

    private final WorkspaceAuthorizationService authorizationService;
    private final RevenueMetricRepository revenueRepository;
    private final ReportingSettingsRepository settingsRepository;
    private final DailyMetricRepository dailyMetricRepository;
    private final AnalyticsDataStateEvaluator dataStateEvaluator;

    public AnalyticsRevenueService(
            WorkspaceAuthorizationService authorizationService,
            RevenueMetricRepository revenueRepository,
            ReportingSettingsRepository settingsRepository,
            DailyMetricRepository dailyMetricRepository,
            AnalyticsDataStateEvaluator dataStateEvaluator
    ) {
        this.authorizationService = authorizationService;
        this.revenueRepository = revenueRepository;
        this.settingsRepository = settingsRepository;
        this.dailyMetricRepository = dailyMetricRepository;
        this.dataStateEvaluator = dataStateEvaluator;
    }

    @Transactional(readOnly = true)
    public AnalyticsRevenueViews.Report revenue(
            UUID actorUserId,
            UUID workspaceId,
            String rawGroupBy,
            LocalDate dateFrom,
            LocalDate dateTo,
            String rawCurrency,
            String rawStatus,
            boolean forecast
    ) {
        authorizationService.requirePermission(actorUserId, workspaceId, AnalyticsPermissions.READ);
        String groupBy = parseGroupBy(rawGroupBy);
        DateRange range = resolveRange(dateFrom, dateTo);
        String currency = normalizeCurrency(rawCurrency);
        String status = parseStatus(rawStatus);
        Instant now = Instant.now();

        List<RevenueMetric> rows = revenueRepository
                .findAllByWorkspaceIdAndMetricDateBetweenOrderByMetricDateAscCurrencyAscStatusAscOfferIdAscNetworkAccountIdAsc(
                        workspaceId, range.from(), range.to());
        List<RevenueMetric> filtered = new ArrayList<>();
        for (RevenueMetric row : rows) {
            if (currency != null && !currency.equals(row.getCurrency())) {
                continue;
            }
            if (status != null && !status.equals(row.getStatus())) {
                continue;
            }
            filtered.add(row);
        }

        Map<BucketKey, BucketAggregate> buckets = new TreeMap<>();
        Map<String, CurrencyAggregate> totals = new TreeMap<>();
        for (RevenueMetric row : filtered) {
            BucketKey key = bucketKey(groupBy, row);
            BucketAggregate aggregate = buckets.computeIfAbsent(
                    key, ignored -> new BucketAggregate(key.label() == null ? null : key.label()));
            aggregate.add(row);
            totals.computeIfAbsent(row.getCurrency(), ignored -> new CurrencyAggregate()).add(row);
        }

        List<AnalyticsRevenueViews.Row> viewRows = new ArrayList<>(buckets.size());
        for (Map.Entry<BucketKey, BucketAggregate> entry : buckets.entrySet()) {
            BucketKey key = entry.getKey();
            viewRows.add(new AnalyticsRevenueViews.Row(
                    key.bucketKey(), entry.getValue().label, key.currency(), key.status(),
                    fmt(entry.getValue().amount), entry.getValue().count));
        }
        List<AnalyticsRevenueViews.CurrencyTotal> byCurrency = new ArrayList<>(totals.size());
        for (Map.Entry<String, CurrencyAggregate> entry : totals.entrySet()) {
            byCurrency.add(new AnalyticsRevenueViews.CurrencyTotal(
                    entry.getKey(), fmt(entry.getValue().amount), entry.getValue().count));
        }

        AnalyticsRevenueViews.Forecast forecastView = forecast
                ? buildForecast(workspaceId, currency, now)
                : null;

        // R3-05: the revenue meta carries the SAME disclosure text as overview/performance, built from the
        // shared AnalyticsDisclosure + AnalyticsDataStateEvaluator over the daily_metrics of the same window
        // and currency (dataState/flags are the analytics data-state of that window; revenue figures themselves
        // come from the 4.7 commission_facts materialization and stay in the original commission currency).
        List<DailyMetric> dailyRows = dailyMetricRepository
                .findAllByWorkspaceIdAndMetricDateBetweenOrderByMetricDateAscCurrencyAsc(
                        workspaceId, range.from(), range.to());
        Set<String> flags = new TreeSet<>();
        Set<LocalDate> dataDays = new TreeSet<>();
        long pendingConversions = 0;
        boolean anyDailyRow = false;
        for (DailyMetric daily : dailyRows) {
            if (currency != null && !currency.equals(daily.getCurrency())) {
                continue;
            }
            anyDailyRow = true;
            dataDays.add(daily.getMetricDate());
            pendingConversions += daily.getConversionsPending();
            flags.addAll(daily.getFlags());
        }
        String dataState = dataStateEvaluator.evaluate(
                workspaceId, flags, anyDailyRow, dataDays, pendingConversions);
        String disclosure = AnalyticsDisclosure.build(
                range.from(), range.to(), currency, dataState, flags);

        AnalyticsRevenueViews.Meta meta = new AnalyticsRevenueViews.Meta(
                range.from(), range.to(), groupBy, currency, status,
                FORMULA_VERSION, TIMEZONE_NOTE, NOTE, disclosure, now);
        return new AnalyticsRevenueViews.Report(
                meta, viewRows, new AnalyticsRevenueViews.Totals(byCurrency), forecastView);
    }

    private AnalyticsRevenueViews.Forecast buildForecast(UUID workspaceId, String currencyFilter, Instant now) {
        ZoneId zone = settingsRepository.findById(workspaceId)
                .map(ReportingSettings::getDisplayTimezone)
                .filter(value -> value != null && !value.isBlank())
                .map(ZoneId::of)
                .orElse(ZoneOffset.UTC);
        LocalDate today = LocalDate.now(zone);
        LocalDate monthStart = today.withDayOfMonth(1);
        LocalDate monthEnd = today.with(TemporalAdjusters.lastDayOfMonth());
        LocalDate avgStart = today.minusDays(FORECAST_AVG_DAYS - 1L);
        LocalDate windowStart = monthStart.isBefore(avgStart) ? monthStart : avgStart;

        List<RevenueMetric> rows = revenueRepository
                .findAllByWorkspaceIdAndMetricDateBetweenOrderByMetricDateAscCurrencyAscStatusAscOfferIdAscNetworkAccountIdAsc(
                        workspaceId, windowStart, today);
        Map<String, BigDecimal> monthByCurrency = new TreeMap<>();
        Map<String, BigDecimal> avgByCurrency = new TreeMap<>();
        for (RevenueMetric row : rows) {
            if (!"APPROVED".equals(row.getStatus())) {
                continue;
            }
            if (currencyFilter != null && !currencyFilter.equals(row.getCurrency())) {
                continue;
            }
            BigDecimal amount = row.getCommissionAmount() == null ? BigDecimal.ZERO : row.getCommissionAmount();
            if (!row.getMetricDate().isBefore(monthStart)) {
                monthByCurrency.merge(row.getCurrency(), amount, BigDecimal::add);
            }
            if (!row.getMetricDate().isBefore(avgStart)) {
                avgByCurrency.merge(row.getCurrency(), amount, BigDecimal::add);
            }
        }
        String currency = currencyFilter;
        if (currency == null) {
            if (monthByCurrency.isEmpty()) {
                return new AnalyticsRevenueViews.Forecast(
                        FORECAST_METHOD, null, null, null, today, monthStart, monthEnd,
                        FORECAST_DISCLAIMER, "NO_APPROVED_DATA");
            }
            if (monthByCurrency.size() > 1) {
                return new AnalyticsRevenueViews.Forecast(
                        FORECAST_METHOD, null, null, null, today, monthStart, monthEnd,
                        FORECAST_DISCLAIMER, "MULTI_CURRENCY");
            }
            currency = monthByCurrency.keySet().iterator().next();
        }
        BigDecimal monthToDate = monthByCurrency.get(currency);
        if (monthToDate == null) {
            return new AnalyticsRevenueViews.Forecast(
                    FORECAST_METHOD, currency, null, null, today, monthStart, monthEnd,
                    FORECAST_DISCLAIMER, "NO_APPROVED_DATA");
        }
        BigDecimal avg = avgByCurrency.getOrDefault(currency, BigDecimal.ZERO)
                .divide(BigDecimal.valueOf(FORECAST_AVG_DAYS), MetricCalculator.SCALE, RoundingMode.HALF_UP);
        long remainingDays = ChronoUnit.DAYS.between(today, monthEnd);
        BigDecimal projected = monthToDate.add(
                avg.multiply(BigDecimal.valueOf(remainingDays))).setScale(MetricCalculator.SCALE, RoundingMode.HALF_UP);
        return new AnalyticsRevenueViews.Forecast(
                FORECAST_METHOD, currency, fmt(monthToDate), fmt(projected),
                today, monthStart, monthEnd, FORECAST_DISCLAIMER, null);
    }

    private static BucketKey bucketKey(String groupBy, RevenueMetric row) {
        return switch (groupBy) {
            case "offer" -> new BucketKey(
                    row.getOfferId() == null ? "UNASSIGNED" : row.getOfferId().toString(),
                    row.getOfferName(), row.getCurrency(), null);
            case "network" -> new BucketKey(
                    row.getNetworkAccountId() == null ? "UNASSIGNED" : row.getNetworkAccountId().toString(),
                    row.getNetworkLabel(), row.getCurrency(), null);
            case "status" -> new BucketKey(row.getStatus(), null, row.getCurrency(), row.getStatus());
            default -> new BucketKey(
                    row.getMetricDate().toString(), null, row.getCurrency(), null);
        };
    }

    private record BucketKey(String bucketKey, String label, String currency, String status)
            implements Comparable<BucketKey> {
        @Override
        public int compareTo(BucketKey other) {
            int cmp = bucketKey.compareTo(other.bucketKey);
            if (cmp != 0) {
                return cmp;
            }
            cmp = currency.compareTo(other.currency);
            if (cmp != 0) {
                return cmp;
            }
            return compareNullable(status, other.status);
        }

        private static int compareNullable(String left, String right) {
            if (left == null && right == null) {
                return 0;
            }
            if (left == null) {
                return -1;
            }
            if (right == null) {
                return 1;
            }
            return left.compareTo(right);
        }
    }

    private static final class BucketAggregate {
        private final String label;
        private BigDecimal amount = BigDecimal.ZERO;
        private int count;

        private BucketAggregate(String label) {
            this.label = label;
        }

        private void add(RevenueMetric row) {
            if (row.getCommissionAmount() != null) {
                amount = amount.add(row.getCommissionAmount());
            }
            count += row.getCommissionCount();
        }
    }

    private static final class CurrencyAggregate {
        private BigDecimal amount = BigDecimal.ZERO;
        private int count;

        private void add(RevenueMetric row) {
            if (row.getCommissionAmount() != null) {
                amount = amount.add(row.getCommissionAmount());
            }
            count += row.getCommissionCount();
        }
    }

    private record DateRange(LocalDate from, LocalDate to) {
    }

    private static DateRange resolveRange(LocalDate dateFrom, LocalDate dateTo) {
        if (dateFrom == null && dateTo == null) {
            LocalDate to = LocalDate.now(ZoneOffset.UTC);
            return new DateRange(to.minusDays(DEFAULT_RANGE_DAYS - 1L), to);
        }
        if (dateFrom == null || dateTo == null) {
            throw new InvalidAnalyticsRequestException("dateFrom and dateTo must be provided together.");
        }
        if (dateFrom.isAfter(dateTo)) {
            throw new InvalidAnalyticsRequestException("dateFrom must not be after dateTo.");
        }
        if (ChronoUnit.DAYS.between(dateFrom, dateTo) + 1 > MAX_RANGE_DAYS) {
            throw new InvalidAnalyticsRequestException("Date range must not exceed 366 days.");
        }
        return new DateRange(dateFrom, dateTo);
    }

    private static String parseGroupBy(String raw) {
        if (raw == null || raw.isBlank()) {
            return "day";
        }
        String value = raw.trim().toLowerCase(Locale.ROOT);
        if (!GROUP_BY_WHITELIST.contains(value)) {
            throw new InvalidAnalyticsRequestException("groupBy is invalid.");
        }
        return value;
    }

    private static String parseStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim().toUpperCase(Locale.ROOT);
        if (!STATUS_WHITELIST.contains(value)) {
            throw new InvalidAnalyticsRequestException("status is invalid.");
        }
        return value;
    }

    private static String normalizeCurrency(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim().toUpperCase(Locale.ROOT);
        if (!value.matches("^[A-Z]{3}$")) {
            throw new InvalidAnalyticsRequestException("currency is invalid.");
        }
        return value;
    }

    private static String fmt(BigDecimal value) {
        return value == null ? null : value.setScale(MetricCalculator.SCALE, RoundingMode.HALF_UP).toPlainString();
    }
}
