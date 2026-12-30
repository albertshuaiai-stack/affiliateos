package com.affiliateos.backend.usage.application;

import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.usage.domain.UsageRecord;
import com.affiliateos.backend.usage.infrastructure.UsageRecordRepository;

import jakarta.persistence.criteria.Predicate;

import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Read-only workspace usage report (4.12.5 Phase 1): {@code usage:read} only
 * (OWNER/ADMIN; MEMBER is denied). Totals and a DAY/MONTH series are computed
 * from append-only usage_records in the requested window (max 366 days).
 * AI cost aggregation from 4.8 tables is not enabled in Phase A; costs are the
 * amounts recorded with each usage record.
 */
@Service
public class UsageQueryService {

    private static final int MAX_SPAN_DAYS = 366;
    private static final Duration DEFAULT_WINDOW = Duration.ofDays(30);
    private static final Pattern METRIC_PATTERN =
            Pattern.compile("^[A-Z][A-Z0-9_]{1,79}$");

    private final UsageRecordRepository usageRecordRepository;
    private final WorkspaceAuthorizationService authorizationService;
    private final Clock clock;

    public UsageQueryService(
            UsageRecordRepository usageRecordRepository,
            WorkspaceAuthorizationService authorizationService,
            Clock clock
    ) {
        this.usageRecordRepository = usageRecordRepository;
        this.authorizationService = authorizationService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public UsageReport getUsage(
            UUID userId,
            UUID workspaceId,
            Instant from,
            Instant to,
            String metric,
            String granularity
    ) {
        authorizationService.requirePermission(
                userId,
                workspaceId,
                UsagePermissions.USAGE_READ
        );
        if ((from == null) != (to == null)) {
            throw new UsageValidationException(
                    "from and to must be provided together."
            );
        }
        Instant effectiveTo = to == null ? clock.instant() : to;
        Instant effectiveFrom = from == null
                ? effectiveTo.minus(DEFAULT_WINDOW)
                : from;
        if (effectiveFrom.isAfter(effectiveTo)) {
            throw new UsageValidationException("from must not be after to.");
        }
        if (Duration.between(effectiveFrom, effectiveTo)
                .compareTo(Duration.ofDays(MAX_SPAN_DAYS)) > 0) {
            throw new UsageValidationException(
                    "The query span must not exceed 366 days."
            );
        }
        String effectiveMetric = metric == null || metric.isBlank()
                ? null
                : metric.trim();
        if (effectiveMetric != null
                && !METRIC_PATTERN.matcher(effectiveMetric).matches()) {
            throw new UsageValidationException(
                    "metric must be uppercase snake case (2-80 characters)."
            );
        }
        String effectiveGranularity = granularity == null || granularity.isBlank()
                ? "DAY"
                : granularity.trim().toUpperCase(java.util.Locale.ROOT);
        if (!"DAY".equals(effectiveGranularity)
                && !"MONTH".equals(effectiveGranularity)) {
            throw new UsageValidationException(
                    "granularity must be DAY or MONTH."
            );
        }

        List<UsageRecord> records = usageRecordRepository.findAll(
                specification(workspaceId, effectiveFrom, effectiveTo, effectiveMetric)
        );

        Map<String, Accumulator> totals = new LinkedHashMap<>();
        Map<String, Accumulator> series = new LinkedHashMap<>();
        for (UsageRecord record : records) {
            String totalKey = record.getMetric()
                    + "|" + record.getUnit()
                    + "|" + (record.getCostCurrency() == null ? "" : record.getCostCurrency());
            totals.computeIfAbsent(totalKey, key -> new Accumulator(
                    record.getMetric(),
                    record.getUnit(),
                    record.getCostCurrency()
            )).add(record);
            String bucket = bucketOf(record.getOccurredAt(), effectiveGranularity);
            series.computeIfAbsent(
                    bucket + "|" + totalKey,
                    key -> new Accumulator(
                            record.getMetric(),
                            record.getUnit(),
                            record.getCostCurrency()
                    ).withBucket(bucket)
            ).add(record);
        }

        List<UsageTotal> totalList = totals.values().stream()
                .sorted(Comparator.comparing(Accumulator::sortKey))
                .map(accumulator -> new UsageTotal(
                        accumulator.metric,
                        accumulator.unit,
                        accumulator.quantity,
                        accumulator.cost,
                        accumulator.currency
                ))
                .toList();
        List<UsageSeriesPoint> seriesList = series.values().stream()
                .sorted(Comparator.comparing(Accumulator::seriesSortKey))
                .map(accumulator -> new UsageSeriesPoint(
                        accumulator.bucket,
                        accumulator.metric,
                        accumulator.unit,
                        accumulator.quantity,
                        accumulator.cost,
                        accumulator.currency
                ))
                .toList();

        return new UsageReport(
                new UsageReport.Period(effectiveFrom, effectiveTo),
                totalList,
                seriesList
        );
    }

    private static Specification<UsageRecord> specification(
            UUID workspaceId,
            Instant from,
            Instant to,
            String metric
    ) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("workspaceId"), workspaceId));
            predicates.add(cb.greaterThanOrEqualTo(root.get("occurredAt"), from));
            predicates.add(cb.lessThanOrEqualTo(root.get("occurredAt"), to));
            if (metric != null) {
                predicates.add(cb.equal(root.get("metric"), metric));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    private static String bucketOf(Instant occurredAt, String granularity) {
        if ("MONTH".equals(granularity)) {
            return YearMonth.from(occurredAt.atZone(ZoneOffset.UTC)).toString();
        }
        LocalDate day = occurredAt.atZone(ZoneOffset.UTC).toLocalDate();
        return day.toString();
    }

    private static final class Accumulator {
        private final String metric;
        private final String unit;
        private final String currency;
        private String bucket;
        private BigDecimal quantity = BigDecimal.ZERO;
        private BigDecimal cost = null;

        private Accumulator(String metric, String unit, String currency) {
            this.metric = metric;
            this.unit = unit;
            this.currency = currency;
        }

        private Accumulator withBucket(String bucket) {
            this.bucket = bucket;
            return this;
        }

        private void add(UsageRecord record) {
            quantity = quantity.add(record.getQuantity());
            if (record.getCostAmount() != null) {
                cost = cost == null
                        ? record.getCostAmount()
                        : cost.add(record.getCostAmount());
            }
        }

        private String sortKey() {
            return metric + "|" + unit + "|" + (currency == null ? "" : currency);
        }

        private String seriesSortKey() {
            return (bucket == null ? "" : bucket) + "|" + sortKey();
        }
    }
}
