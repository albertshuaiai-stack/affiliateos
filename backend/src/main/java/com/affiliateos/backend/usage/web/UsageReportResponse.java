package com.affiliateos.backend.usage.web;

import com.affiliateos.backend.usage.application.UsageReport;
import com.affiliateos.backend.usage.application.UsageSeriesPoint;
import com.affiliateos.backend.usage.application.UsageTotal;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record UsageReportResponse(
        Period period,
        List<Total> totals,
        List<SeriesPoint> series
) {

    public record Period(Instant from, Instant to) {
    }

    public record Total(
            String metric,
            String unit,
            BigDecimal quantity,
            BigDecimal costAmount,
            String costCurrency
    ) {
    }

    public record SeriesPoint(
            String bucket,
            String metric,
            String unit,
            BigDecimal quantity,
            BigDecimal costAmount,
            String costCurrency
    ) {
    }

    public static UsageReportResponse from(UsageReport report) {
        return new UsageReportResponse(
                new Period(report.period().from(), report.period().to()),
                report.totals().stream().map(UsageReportResponse::fromTotal).toList(),
                report.series().stream().map(UsageReportResponse::fromPoint).toList()
        );
    }

    private static Total fromTotal(UsageTotal total) {
        return new Total(
                total.metric(),
                total.unit(),
                total.quantity(),
                total.costAmount(),
                total.costCurrency()
        );
    }

    private static SeriesPoint fromPoint(UsageSeriesPoint point) {
        return new SeriesPoint(
                point.bucket(),
                point.metric(),
                point.unit(),
                point.quantity(),
                point.costAmount(),
                point.costCurrency()
        );
    }
}
