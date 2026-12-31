package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.infrastructure.TrackingFactsQuery;

import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;

/**
 * Data-state rule per 词典 v1 / 4.6.4 FINAL definition, shared by the 4.10.4
 * report APIs and the 4.10.6 CSV export (review 4.10.4 P1-2):
 * UNKNOWN when the window has no rows; PROVISIONAL when any row carries a
 * quality flag (FX_MISSING / MULTI_CURRENCY / MISSING_MAPPING /
 * MISSING_METRICS / NO_COST_CURRENCY / UNMATCHED_EXCLUDED), when pending
 * conversions exist in the window, or when any data day is newer than today
 * (UTC) - affiliateos.analytics.final-cutoff-days (default 92, conservative
 * UTC instead of the account time zone); otherwise FINAL only when every data
 * day is COMPLETE in 4.6 metric_day_state, PARTIAL when only some data days
 * are COMPLETE, PROVISIONAL when no data day is COMPLETE / no day-state rows.
 * STATUS_RESTATED is not emitted by 4.10 in Phase A.
 */
@Component
public class AnalyticsDataStateEvaluator {

    private final TrackingFactsQuery factsQuery;
    private final AnalyticsProperties properties;

    public AnalyticsDataStateEvaluator(
            TrackingFactsQuery factsQuery,
            AnalyticsProperties properties
    ) {
        this.factsQuery = factsQuery;
        this.properties = properties;
    }

    public String evaluate(
            java.util.UUID workspaceId,
            Set<String> flags,
            boolean hasRows,
            Set<LocalDate> dataDays,
            long pendingConversions
    ) {
        if (!hasRows) {
            return "UNKNOWN";
        }
        if (flags != null && !flags.isEmpty() || pendingConversions > 0) {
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
        LocalDate min = dataDays.stream().min(LocalDate::compareTo).orElseThrow();
        LocalDate max = dataDays.stream().max(LocalDate::compareTo).orElseThrow();
        Map<LocalDate, int[]> states = factsQuery.metricDayStates(workspaceId, min, max);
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
}
