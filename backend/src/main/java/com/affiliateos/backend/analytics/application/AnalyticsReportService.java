package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.domain.AnalyticsFormulaVersion;
import com.affiliateos.backend.analytics.domain.CampaignMetric;
import com.affiliateos.backend.analytics.domain.DailyMetric;
import com.affiliateos.backend.analytics.domain.MetricRefreshRun;
import com.affiliateos.backend.analytics.domain.RefreshRunStatus;
import com.affiliateos.backend.analytics.domain.ReportingSettings;
import com.affiliateos.backend.analytics.infrastructure.CampaignMetricRepository;
import com.affiliateos.backend.analytics.infrastructure.DailyMetricRepository;
import com.affiliateos.backend.analytics.infrastructure.MetricRefreshRunRepository;
import com.affiliateos.backend.analytics.infrastructure.ReportingSettingsRepository;
import com.affiliateos.backend.analytics.infrastructure.TrackingFactsQuery;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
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
import java.util.function.Function;

/**
 * 4.10.4 query layer over the materialized daily_metrics / campaign_metrics
 * (overview, timeseries, performance). Period filters use metric_date
 * (source account-local day) inclusive; default last 30 days, max 366 days;
 * analytics:read only (OWNER/ADMIN); every response is no-store at the
 * controller. KPIs come from {@link MetricCalculator} (formula v2) computed on
 * aggregated measures - never stored twice.
 *
 * <p>Currency rule (review P2-2): money/KPIs are computed inside ONE currency
 * bucket only. overview without currency returns byCurrency[] (each with its
 * own totals/kpis) and leaves top-level totals/kpis empty; timeseries emits one
 * point per (bucket, currency); performance emits one row per (dimension,
 * currency). Counts are never summed across currency buckets by this service
 * and must not be summed by callers.</p>
 *
 * <p>R3-05: when any row in the selected window carries FX_MISSING or
 * MULTI_CURRENCY the normalized commission is unknown, so epc/roas/roi and the
 * contribution margin (estimate) are NULL (never 0 or an estimate).</p>
 */
@Service
public class AnalyticsReportService {

    public static final int MAX_RANGE_DAYS = 366;
    public static final int DEFAULT_RANGE_DAYS = 30;

    private static final int SCALE = MetricCalculator.SCALE;

    private static final Set<String> TIMESERIES_METRICS = Set.of(
            "clicks", "impressions", "cost", "conversions_approved", "commission_approved",
            "roas", "epc", "cpa", "cvr", "ctr");

    private static final Set<String> SORT_FIELDS = Set.of(
            "cost", "clicks", "impressions", "conversions_approved", "conversions_pending",
            "commission_approved", "commission_pending", "roas", "epc", "cpa", "cvr", "ctr",
            "contributionMargin");

    private static final Set<String> NORMALIZATION_FLAGS = Set.of("FX_MISSING", "MULTI_CURRENCY");

    private final WorkspaceAuthorizationService authorizationService;
    private final DailyMetricRepository dailyMetricRepository;
    private final CampaignMetricRepository campaignMetricRepository;
    private final MetricRefreshRunRepository runRepository;
    private final ReportingSettingsRepository settingsRepository;
    private final TrackingFactsQuery factsQuery;
    private final AnalyticsProperties properties;

    public AnalyticsReportService(
            WorkspaceAuthorizationService authorizationService,
            DailyMetricRepository dailyMetricRepository,
            CampaignMetricRepository campaignMetricRepository,
            MetricRefreshRunRepository runRepository,
            ReportingSettingsRepository settingsRepository,
            TrackingFactsQuery factsQuery,
            AnalyticsProperties properties
    ) {
        this.authorizationService = authorizationService;
        this.dailyMetricRepository = dailyMetricRepository;
        this.campaignMetricRepository = campaignMetricRepository;
        this.runRepository = runRepository;
        this.settingsRepository = settingsRepository;
        this.factsQuery = factsQuery;
        this.properties = properties;
    }

    // ------------------------------------------------------------------ overview

    @Transactional(readOnly = true)
    public AnalyticsReportViews.Overview overview(
            UUID actorUserId,
            UUID workspaceId,
            LocalDate dateFrom,
            LocalDate dateTo,
            String rawCurrency
    ) {
        authorizationService.requirePermission(actorUserId, workspaceId, AnalyticsPermissions.READ);
        DateRange range = resolveRange(dateFrom, dateTo);
        String currency = normalizeCurrency(rawCurrency);

        List<DailyMetric> rows = dailyMetricRepository
                .findAllByWorkspaceIdAndMetricDateBetweenOrderByMetricDateAscCurrencyAsc(
                        workspaceId, range.from(), range.to());
        List<DailyMetric> filtered = currency == null
                ? rows
                : rows.stream().filter(row -> currency.equals(row.getCurrency())).toList();

        Map<String, Aggregate> byCurrency = new TreeMap<>();
        Set<LocalDate> dataDays = new TreeSet<>();
        long pendingConversions = 0;
        for (DailyMetric row : filtered) {
            dataDays.add(row.getMetricDate());
            pendingConversions += row.getConversionsPending();
            byCurrency.computeIfAbsent(row.getCurrency(), key -> new Aggregate()).add(row);
        }
        List<AnalyticsReportViews.CurrencyBreakdown> breakdowns = new ArrayList<>();
        for (Map.Entry<String, Aggregate> entry : byCurrency.entrySet()) {
            Aggregate aggregate = entry.getValue();
            breakdowns.add(new AnalyticsReportViews.CurrencyBreakdown(
                    entry.getKey(), totals(aggregate, true), kpis(aggregate)));
        }

        AnalyticsReportViews.Totals totals = null;
        AnalyticsReportViews.Kpis kpis = null;
        if (currency != null) {
            if (!breakdowns.isEmpty()) {
                totals = breakdowns.get(0).totals();
                kpis = breakdowns.get(0).kpis();
            } else {
                Aggregate empty = new Aggregate();
                totals = totals(empty, true);
                kpis = kpis(empty);
            }
        }
        Set<String> flags = flags(filtered);
        AnalyticsReportViews.Meta meta = meta(
                workspaceId, range, currency, flags, !filtered.isEmpty(), dataDays, pendingConversions);
        return new AnalyticsReportViews.Overview(meta, totals, kpis, breakdowns);
    }

    // ------------------------------------------------------------------ timeseries

    @Transactional(readOnly = true)
    public AnalyticsReportViews.Timeseries timeseries(
            UUID actorUserId,
            UUID workspaceId,
            String rawMetric,
            String rawGroupBy,
            LocalDate dateFrom,
            LocalDate dateTo,
            String rawCurrency,
            UUID campaignId,
            UUID offerId,
            String channel,
            UUID contentAssetId
    ) {
        authorizationService.requirePermission(actorUserId, workspaceId, AnalyticsPermissions.READ);
        String metric = parseTimeseriesMetric(rawMetric);
        BucketGranularity granularity = parseBucketGranularity(rawGroupBy);
        DateRange range = resolveRange(dateFrom, dateTo);
        String currency = normalizeCurrency(rawCurrency);
        String channelFilter = channel == null || channel.isBlank() ? null : channel.trim();
        boolean filtered = campaignId != null || offerId != null || channelFilter != null || contentAssetId != null;

        Map<BucketKey, Aggregate> buckets = new TreeMap<>(BucketKey.ORDER);
        Set<LocalDate> dataDays = new TreeSet<>();
        long pendingConversions = 0;
        boolean anyRow = false;
        if (!filtered) {
            for (DailyMetric row : dailyMetricRepository
                    .findAllByWorkspaceIdAndMetricDateBetweenOrderByMetricDateAscCurrencyAsc(
                            workspaceId, range.from(), range.to())) {
                if (currency != null && !currency.equals(row.getCurrency())) {
                    continue;
                }
                anyRow = true;
                dataDays.add(row.getMetricDate());
                pendingConversions += row.getConversionsPending();
                buckets.computeIfAbsent(
                        bucketKey(granularity, row.getMetricDate(), row.getCurrency()),
                        key -> new Aggregate()).add(row);
            }
        } else {
            for (CampaignMetric row : campaignMetricRepository
                    .findAllByWorkspaceIdAndMetricDateBetweenOrderByMetricDateAscCurrencyAsc(
                            workspaceId, range.from(), range.to())) {
                if (currency != null && !currency.equals(row.getCurrency())) {
                    continue;
                }
                if (campaignId != null && !campaignId.equals(row.getCampaignId())) {
                    continue;
                }
                if (offerId != null && !offerId.equals(row.getOfferId())) {
                    continue;
                }
                if (channelFilter != null && !channelFilter.equals(row.getChannel())) {
                    continue;
                }
                if (contentAssetId != null && !contentAssetId.equals(row.getContentAssetId())) {
                    continue;
                }
                anyRow = true;
                dataDays.add(row.getMetricDate());
                pendingConversions += row.getConversionsPending();
                buckets.computeIfAbsent(
                        bucketKey(granularity, row.getMetricDate(), row.getCurrency()),
                        key -> new Aggregate()).add(row);
            }
        }

        List<AnalyticsReportViews.Point> points = new ArrayList<>();
        Set<String> allFlags = new TreeSet<>();
        for (Map.Entry<BucketKey, Aggregate> entry : buckets.entrySet()) {
            Aggregate aggregate = entry.getValue();
            allFlags.addAll(aggregate.flags);
            points.add(new AnalyticsReportViews.Point(
                    entry.getKey().start(), entry.getKey().end(),
                    timeseriesValue(metric, aggregate), entry.getKey().currency()));
        }
        AnalyticsReportViews.Meta meta = meta(
                workspaceId, range, currency, allFlags, anyRow, dataDays, pendingConversions);
        return new AnalyticsReportViews.Timeseries(meta, points);
    }

    // ------------------------------------------------------------------ performance

    @Transactional(readOnly = true)
    public AnalyticsReportViews.Performance performance(
            UUID actorUserId,
            UUID workspaceId,
            String rawGroupBy,
            LocalDate dateFrom,
            LocalDate dateTo,
            String rawCurrency,
            String rawStatus,
            String rawSortBy,
            boolean desc,
            int page,
            int size
    ) {
        authorizationService.requirePermission(actorUserId, workspaceId, AnalyticsPermissions.READ);
        String groupBy = parsePerformanceGroupBy(rawGroupBy);
        DateRange range = resolveRange(dateFrom, dateTo);
        String currency = normalizeCurrency(rawCurrency);
        String status = parseStatus(rawStatus);
        String sortBy = parseSortBy(rawSortBy);
        if (page < 0 || size < 1 || size > 100) {
            throw new InvalidAnalyticsRequestException("page/size are out of range.");
        }

        Map<PerfKey, Aggregate> groups = new LinkedHashMap<>();
        Set<LocalDate> dataDays = new TreeSet<>();
        long pendingConversions = 0;
        boolean anyRow = false;
        Set<String> allFlags = new TreeSet<>();
        for (CampaignMetric row : campaignMetricRepository
                .findAllByWorkspaceIdAndMetricDateBetweenOrderByMetricDateAscCurrencyAsc(
                        workspaceId, range.from(), range.to())) {
            if (currency != null && !currency.equals(row.getCurrency())) {
                continue;
            }
            anyRow = true;
            dataDays.add(row.getMetricDate());
            pendingConversions += row.getConversionsPending();
            allFlags.addAll(row.getFlags());
            groups.computeIfAbsent(performanceKey(groupBy, row), key -> new Aggregate()).add(row);
        }

        List<Map.Entry<PerfKey, Aggregate>> entries = new ArrayList<>();
        for (Map.Entry<PerfKey, Aggregate> entry : groups.entrySet()) {
            Aggregate aggregate = entry.getValue();
            if ("SPENT".equals(status) && aggregate.cost.signum() <= 0) {
                continue;
            }
            if ("CONVERTED".equals(status) && aggregate.conversions[0] <= 0) {
                continue;
            }
            entries.add(entry);
        }
        Comparator<Map.Entry<PerfKey, Aggregate>> comparator = (left, right) -> {
            int cmp = compareNullable(
                    sortValue(left.getValue(), sortBy, groupBy, left.getKey()),
                    sortValue(right.getValue(), sortBy, groupBy, right.getKey()),
                    desc);
            if (cmp != 0) {
                return cmp;
            }
            return left.getKey().compareTo(right.getKey());
        };
        entries.sort(comparator);

        int total = entries.size();
        int totalPages = total == 0 ? 0 : (total + size - 1) / size;
        int fromIndex = Math.min(page * size, total);
        int toIndex = Math.min(fromIndex + size, total);
        List<AnalyticsReportViews.PerformanceRow> rows = new ArrayList<>();
        for (Map.Entry<PerfKey, Aggregate> entry : entries.subList(fromIndex, toIndex)) {
            Aggregate aggregate = entry.getValue();
            rows.add(new AnalyticsReportViews.PerformanceRow(
                    entry.getKey().key(), entry.getKey().currency(),
                    measures(aggregate), kpis(aggregate)));
        }
        AnalyticsReportViews.Meta meta = meta(
                workspaceId, range, currency, allFlags, anyRow, dataDays, pendingConversions);
        return new AnalyticsReportViews.Performance(meta, rows, page, size, total, totalPages);
    }

    // ------------------------------------------------------------------ helpers

    private record DateRange(LocalDate from, LocalDate to) {
    }

    private record BucketKey(LocalDate start, LocalDate end, String currency) {
        static final Comparator<BucketKey> ORDER = Comparator.comparing(BucketKey::start)
                .thenComparing(BucketKey::currency);
    }

    private record PerfKey(AnalyticsReportViews.Key key, String currency)
            implements Comparable<PerfKey> {

        @Override
        public int compareTo(PerfKey other) {
            int cmp = currency.compareTo(other.currency);
            if (cmp != 0) {
                return cmp;
            }
            cmp = String.valueOf(key.id()).compareTo(String.valueOf(other.key().id()));
            if (cmp != 0) {
                return cmp;
            }
            return String.valueOf(key.label()).compareTo(String.valueOf(other.key().label()));
        }
    }

    private enum BucketGranularity {
        DAY, WEEK, MONTH
    }

    private static final class Aggregate {
        long impressions;
        long clicks;
        BigDecimal cost = BigDecimal.ZERO;
        // order: approved, pending, rejected, reversed
        final int[] conversions = new int[4];
        final BigDecimal[] commission = {
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO};
        int unmatchedConversions;
        BigDecimal unmatchedCommission = BigDecimal.ZERO;
        final Set<String> flags = new TreeSet<>();

        void add(DailyMetric row) {
            impressions += row.getImpressions();
            clicks += row.getClicks();
            cost = cost.add(row.getCostAmount());
            conversions[0] += row.getConversionsApproved();
            conversions[1] += row.getConversionsPending();
            conversions[2] += row.getConversionsRejected();
            conversions[3] += row.getConversionsReversed();
            commission[0] = commission[0].add(row.getCommissionApproved());
            commission[1] = commission[1].add(row.getCommissionPending());
            commission[2] = commission[2].add(row.getCommissionRejected());
            commission[3] = commission[3].add(row.getCommissionReversed());
            unmatchedConversions += row.getUnmatchedConversions();
            unmatchedCommission = unmatchedCommission.add(row.getUnmatchedCommission());
            flags.addAll(row.getFlags());
        }

        void add(CampaignMetric row) {
            impressions += row.getImpressions();
            clicks += row.getClicks();
            cost = cost.add(row.getCostAmount());
            conversions[0] += row.getConversionsApproved();
            conversions[1] += row.getConversionsPending();
            conversions[2] += row.getConversionsRejected();
            conversions[3] += row.getConversionsReversed();
            commission[0] = commission[0].add(row.getCommissionApproved());
            commission[1] = commission[1].add(row.getCommissionPending());
            commission[2] = commission[2].add(row.getCommissionRejected());
            commission[3] = commission[3].add(row.getCommissionReversed());
            flags.addAll(row.getFlags());
        }

        boolean normalizedUnavailable() {
            return flags.contains("FX_MISSING") || flags.contains("MULTI_CURRENCY");
        }

        BigDecimal normalizedCommission() {
            return normalizedUnavailable() ? null : commission[0];
        }
    }

    private DateRange resolveRange(LocalDate dateFrom, LocalDate dateTo) {
        if ((dateFrom == null) != (dateTo == null)) {
            throw new InvalidAnalyticsRequestException("dateFrom and dateTo must be provided together.");
        }
        if (dateFrom == null) {
            LocalDate to = LocalDate.now(ZoneOffset.UTC);
            return new DateRange(to.minusDays(DEFAULT_RANGE_DAYS - 1L), to);
        }
        if (dateFrom.isAfter(dateTo)) {
            throw new InvalidAnalyticsRequestException("dateFrom must not be after dateTo.");
        }
        if (ChronoUnit.DAYS.between(dateFrom, dateTo) + 1 > MAX_RANGE_DAYS) {
            throw new InvalidAnalyticsRequestException("Date range must not exceed 366 days.");
        }
        return new DateRange(dateFrom, dateTo);
    }

    private static String normalizeCurrency(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String currency = raw.trim().toUpperCase(Locale.ROOT);
        if (!currency.matches("^[A-Z]{3}$")) {
            throw new InvalidAnalyticsRequestException("currency is invalid.");
        }
        return currency;
    }

    private static String parseTimeseriesMetric(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new InvalidAnalyticsRequestException("metric is required.");
        }
        String metric = raw.trim().toLowerCase(Locale.ROOT);
        if (!TIMESERIES_METRICS.contains(metric)) {
            throw new InvalidAnalyticsRequestException("metric is not supported.");
        }
        return metric;
    }

    private static BucketGranularity parseBucketGranularity(String raw) {
        if (raw == null || raw.isBlank()) {
            return BucketGranularity.DAY;
        }
        try {
            return BucketGranularity.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new InvalidAnalyticsRequestException("groupBy is invalid (day|week|month).");
        }
    }

    private static String parsePerformanceGroupBy(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new InvalidAnalyticsRequestException("groupBy is required (campaign|offer|channel|content).");
        }
        String value = raw.trim().toUpperCase(Locale.ROOT);
        if (!Set.of("CAMPAIGN", "OFFER", "CHANNEL", "CONTENT").contains(value)) {
            throw new InvalidAnalyticsRequestException("groupBy is invalid (campaign|offer|channel|content).");
        }
        return value;
    }

    private static String parseStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return "ALL";
        }
        String value = raw.trim().toUpperCase(Locale.ROOT);
        if (!Set.of("ALL", "SPENT", "CONVERTED").contains(value)) {
            throw new InvalidAnalyticsRequestException("status is invalid (all|spent|converted).");
        }
        return value;
    }

    private static String parseSortBy(String raw) {
        if (raw == null || raw.isBlank()) {
            return "cost";
        }
        String value = raw.trim();
        if (!SORT_FIELDS.contains(value)) {
            throw new InvalidAnalyticsRequestException("sortBy is not supported.");
        }
        return value;
    }

    private static BucketKey bucketKey(BucketGranularity granularity, LocalDate date, String currency) {
        return switch (granularity) {
            case DAY -> new BucketKey(date, date, currency);
            case WEEK -> {
                LocalDate start = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                yield new BucketKey(start, start.plusDays(6), currency);
            }
            case MONTH -> {
                LocalDate start = date.withDayOfMonth(1);
                yield new BucketKey(start, date.with(TemporalAdjusters.lastDayOfMonth()), currency);
            }
        };
    }

    private static PerfKey performanceKey(String groupBy, CampaignMetric row) {
        return switch (groupBy) {
            case "CAMPAIGN" -> new PerfKey(new AnalyticsReportViews.Key(
                    row.getCampaignId() == null ? null : row.getCampaignId().toString(),
                    row.getCampaignName(), "CAMPAIGN"), row.getCurrency());
            case "OFFER" -> new PerfKey(new AnalyticsReportViews.Key(
                    row.getOfferId() == null ? null : row.getOfferId().toString(),
                    row.getOfferName(), "OFFER"), row.getCurrency());
            case "CHANNEL" -> new PerfKey(new AnalyticsReportViews.Key(
                    row.getChannel(), row.getChannelLabel(), "CHANNEL"), row.getCurrency());
            default -> new PerfKey(new AnalyticsReportViews.Key(
                    row.getContentAssetId() == null ? null : row.getContentAssetId().toString(),
                    row.getContentTitle(), "CONTENT"), row.getCurrency());
        };
    }

    private static Set<String> flags(List<DailyMetric> rows) {
        Set<String> flags = new TreeSet<>();
        for (DailyMetric row : rows) {
            flags.addAll(row.getFlags());
        }
        return flags;
    }

    private static AnalyticsReportViews.Totals totals(Aggregate aggregate, boolean withUnmatched) {
        int unmatchedConversions = 0;
        BigDecimal unmatchedCommission = BigDecimal.ZERO;
        if (withUnmatched) {
            unmatchedConversions = aggregate.unmatchedConversions;
            unmatchedCommission = aggregate.unmatchedCommission;
        }
        return new AnalyticsReportViews.Totals(
                aggregate.impressions,
                aggregate.clicks,
                fmt(aggregate.cost),
                new AnalyticsReportViews.Conversions(
                        aggregate.conversions[0], aggregate.conversions[1],
                        aggregate.conversions[2], aggregate.conversions[3]),
                new AnalyticsReportViews.Commission(
                        fmt(aggregate.commission[0]), fmt(aggregate.commission[1]),
                        fmt(aggregate.commission[2]), fmt(aggregate.commission[3])),
                new AnalyticsReportViews.Unmatched(unmatchedConversions, fmt(unmatchedCommission)));
    }

    private static AnalyticsReportViews.Measures measures(Aggregate aggregate) {
        return new AnalyticsReportViews.Measures(
                aggregate.impressions,
                aggregate.clicks,
                fmt(aggregate.cost),
                new AnalyticsReportViews.Conversions(
                        aggregate.conversions[0], aggregate.conversions[1],
                        aggregate.conversions[2], aggregate.conversions[3]),
                new AnalyticsReportViews.Commission(
                        fmt(aggregate.commission[0]), fmt(aggregate.commission[1]),
                        fmt(aggregate.commission[2]), fmt(aggregate.commission[3])));
    }

    private static MetricCalculator.Kpis computeKpis(Aggregate aggregate) {
        return MetricCalculator.compute(
                aggregate.impressions, aggregate.clicks, aggregate.cost,
                aggregate.conversions[0], aggregate.normalizedCommission());
    }

    private static AnalyticsReportViews.Kpis kpis(Aggregate aggregate) {
        MetricCalculator.Kpis computed = computeKpis(aggregate);
        return new AnalyticsReportViews.Kpis(
                fmt(computed.ctr()), fmt(computed.cvr()), fmt(computed.cpa()),
                fmt(computed.epc()), fmt(computed.roas()), fmt(computed.roi()),
                fmt(computed.contributionMargin()));
    }

    private static Object timeseriesValue(String metric, Aggregate aggregate) {
        MetricCalculator.Kpis computed = computeKpis(aggregate);
        return switch (metric) {
            case "clicks" -> aggregate.clicks;
            case "impressions" -> aggregate.impressions;
            case "cost" -> fmt(aggregate.cost);
            case "conversions_approved" -> (long) aggregate.conversions[0];
            case "commission_approved" -> fmt(aggregate.normalizedCommission());
            case "roas" -> fmt(computed.roas());
            case "epc" -> fmt(computed.epc());
            case "cpa" -> fmt(computed.cpa());
            case "cvr" -> fmt(computed.cvr());
            default -> fmt(computed.ctr());
        };
    }

    private static BigDecimal sortValue(
            Aggregate aggregate,
            String sortBy,
            String groupBy,
            PerfKey key
    ) {
        MetricCalculator.Kpis computed = computeKpis(aggregate);
        return switch (sortBy) {
            case "cost" -> aggregate.cost;
            case "clicks" -> BigDecimal.valueOf(aggregate.clicks);
            case "impressions" -> BigDecimal.valueOf(aggregate.impressions);
            case "conversions_approved" -> BigDecimal.valueOf(aggregate.conversions[0]);
            case "conversions_pending" -> BigDecimal.valueOf(aggregate.conversions[1]);
            case "commission_approved" -> aggregate.normalizedCommission();
            case "commission_pending" -> aggregate.normalizedUnavailable()
                    ? null : aggregate.commission[1];
            case "roas" -> computed.roas();
            case "epc" -> computed.epc();
            case "cpa" -> computed.cpa();
            case "cvr" -> computed.cvr();
            case "ctr" -> computed.ctr();
            default -> computed.contributionMargin();
        };
    }

    private static int compareNullable(BigDecimal left, BigDecimal right, boolean desc) {
        if (left == null && right == null) {
            return 0;
        }
        if (left == null) {
            return 1;
        }
        if (right == null) {
            return -1;
        }
        int cmp = left.compareTo(right);
        return desc ? -cmp : cmp;
    }

    private AnalyticsReportViews.Meta meta(
            UUID workspaceId,
            DateRange range,
            String currency,
            Set<String> flags,
            boolean hasRows,
            Set<LocalDate> dataDays,
            long pendingConversions
    ) {
        Instant now = Instant.now();
        MetricRefreshRun lastSucceeded = runRepository
                .findFirstByWorkspaceIdAndStatusOrderByFinishedAtDescIdDesc(
                        workspaceId, RefreshRunStatus.SUCCEEDED).orElse(null);
        MetricRefreshRun latest = lastSucceeded != null
                ? lastSucceeded
                : runRepository.findFirstByWorkspaceIdOrderByCreatedAtDescIdDesc(workspaceId).orElse(null);
        AnalyticsReportViews.Freshness freshness = new AnalyticsReportViews.Freshness(
                latest == null ? null : latest.getId(),
                lastSucceeded == null ? null : lastSucceeded.getFinishedAt(),
                dailyMetricRepository.findFirstByWorkspaceIdOrderByMetricDateDesc(workspaceId)
                        .map(DailyMetric::getMetricDate).orElse(null));
        String displayTimezone = settingsRepository.findById(workspaceId)
                .map(ReportingSettings::getDisplayTimezone)
                .orElse(ReportingSettings.DEFAULT_TIMEZONE);
        String dataState = dataState(workspaceId, flags, hasRows, dataDays, pendingConversions);
        return new AnalyticsReportViews.Meta(
                range.from(), range.to(), currency, now, freshness,
                AnalyticsFormulaVersion.CURRENT,
                "metric_date = source account-local date; display=" + displayTimezone,
                dataState, new ArrayList<>(flags),
                disclosure(range, currency, dataState, flags));
    }

    /**
     * Data state per 词典 v1 / 4.6.4 FINAL rule (review 4.10.4 P1-2):
     * UNKNOWN when the window has no rows; PROVISIONAL when any row carries a
     * quality flag (FX_MISSING / MULTI_CURRENCY / MISSING_MAPPING /
     * MISSING_METRICS / NO_COST_CURRENCY / UNMATCHED_EXCLUDED), when pending
     * conversions exist in the window, or when any data day is newer than
     * today (UTC) - 92 days (affiliateos.analytics.final-cutoff-days,
     * conservative UTC instead of the account time zone); otherwise FINAL only
     * when every data day is COMPLETE in 4.6 metric_day_state, PARTIAL when
     * only some data days are COMPLETE. STATUS_RESTATED is not emitted by 4.10
     * in Phase A.
     */
    private String dataState(
            UUID workspaceId,
            Set<String> flags,
            boolean hasRows,
            Set<LocalDate> dataDays,
            long pendingConversions
    ) {
        if (!hasRows) {
            return "UNKNOWN";
        }
        if (!flags.isEmpty() || pendingConversions > 0) {
            return "PROVISIONAL";
        }
        LocalDate cutoff = LocalDate.now(ZoneOffset.UTC).minusDays(properties.getFinalCutoffDays());
        for (LocalDate day : dataDays) {
            if (day.isAfter(cutoff)) {
                return "PROVISIONAL";
            }
        }
        if (dataDays.isEmpty()) {
            return "PROVISIONAL";
        }
        Map<LocalDate, int[]> states = factsQuery.metricDayStates(
                workspaceId, dataDays.iterator().next(), dataDays.stream().max(LocalDate::compareTo).orElseThrow());
        int completeDays = 0;
        for (LocalDate day : dataDays) {
            int[] counts = states.get(day);
            if (counts != null && counts[0] > 0 && counts[1] == counts[0]) {
                completeDays++;
            }
        }
        if (completeDays == dataDays.size()) {
            return "FINAL";
        }
        return completeDays > 0 ? "PARTIAL" : "PROVISIONAL";
    }

    private static String disclosure(
            DateRange range,
            String currency,
            String dataState,
            Set<String> flags
    ) {
        String scope = currency == null ? "按币种分列" : currency;
        String flagText = flags.isEmpty() ? "无" : String.join(",", flags);
        String fx = flags.contains("FX_MISSING") || flags.contains("MULTI_CURRENCY")
                ? "未含 FX" : "见行内 fx_rate_avg";
        return "本报表为可归因贡献毛利（估算）/贡献利润，不是净利润；未含其他成本（内容、工具/软件、人工、退款/税、其他渠道投放等）。"
                + "时间窗 " + range.from() + "–" + range.to() + "（源账户本地日）｜币种 " + scope
                + "｜数据状态：" + dataState + " " + flagText
                + "｜公式 v2｜佣金折算：" + fx + "。";
    }

    private static String fmt(BigDecimal value) {
        return value == null ? null : value.setScale(SCALE, RoundingMode.HALF_UP).toPlainString();
    }
}
