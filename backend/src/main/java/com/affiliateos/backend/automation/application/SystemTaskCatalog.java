package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.domain.MisfirePolicy;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * Phase 1 system task catalog. Entries are only materialized into
 * scheduled_jobs when a TaskHandler for the task type is registered; the
 * optional analytics.export (ONE_OFF, created by 4.10) is not part of the static
 * catalog in M1; tracking.reconciliation.recompute (4.6) is materialized daily
 * at 01:45 UTC with windowDays=2 when its TaskHandler is registered.
 */
@Component
public class SystemTaskCatalog {

    public static final String TASK_KEY_COMMISSION_SYNC = "sys.commission.sync_conversions";
    public static final String TASK_KEY_METRIC_REFRESH = "sys.analytics.metric_refresh";
    public static final String TASK_KEY_TRACKING_RECONCILIATION = "sys.tracking_reconciliation";

    public record Definition(
            String taskKey,
            String taskType,
            String cronExpression,
            String timezone,
            MisfirePolicy misfirePolicy,
            int catchUpLimit,
            Map<String, Object> defaultConfig
    ) {
    }

    private static final List<Definition> DEFINITIONS = List.of(
            new Definition(
                    TASK_KEY_COMMISSION_SYNC,
                    "commission.sync_conversions",
                    "0 0 * * * *",
                    "UTC",
                    MisfirePolicy.SKIP,
                    1,
                    Map.of()
            ),
            new Definition(
                    TASK_KEY_METRIC_REFRESH,
                    "analytics.metric_refresh",
                    "0 */15 * * * *",
                    "UTC",
                    MisfirePolicy.SKIP,
                    1,
                    Map.of()
            ),
            new Definition(
                    TASK_KEY_TRACKING_RECONCILIATION,
                    "tracking.reconciliation.recompute",
                    "0 45 1 * * *",
                    "UTC",
                    MisfirePolicy.SKIP,
                    1,
                    Map.of("windowDays", 2)
            )
    );

    public List<Definition> definitions() {
        return DEFINITIONS;
    }
}
