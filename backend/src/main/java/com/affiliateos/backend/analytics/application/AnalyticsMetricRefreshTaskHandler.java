package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.application.AnalyticsScheduledRefreshService.Outcome;
import com.affiliateos.backend.analytics.application.AnalyticsScheduledRefreshService.Window;
import com.affiliateos.backend.automation.api.TaskContext;
import com.affiliateos.backend.automation.api.TaskDescriptor;
import com.affiliateos.backend.automation.api.TaskHandler;
import com.affiliateos.backend.automation.api.TaskResult;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 4.10.7 / 4.9 linkage: task handler for taskType {@code analytics.metric_refresh}
 * (system catalog key {@code sys.analytics.metric_refresh}, CRON every 15 min
 * UTC, misfire SKIP, defaultConfig {}). When the 4.9 runtime materializes the
 * catalog job and executes the task run, this handler refreshes the incremental
 * window: by default [today(UTC) - windowDays, today(UTC) - 1] with
 * windowDays=2 (1..31 configurable), or an explicit {dateFrom, dateTo} pair
 * (<= 366 days). Each execution creates a SCHEDULED_INCREMENTAL refresh run
 * (requested_by null; no audit - run table only, design §6) and executes it
 * via MetricRefreshExecutor. If any active run exists (QUEUED/RUNNING) the
 * task is SKIPPED with reason ACTIVE_RUN (single active run per workspace);
 * a task retry (same taskRunId) reuses the run created by the first attempt
 * (idempotency key {@code task:{taskRunId}}) and is SKIPPED with reason
 * IDEMPOTENT. A FAILED refresh run is reported as retryable task failure
 * (ANALYTICS_REFRESH_FAILED); PARTIAL is reported as success with day counts.
 * Idempotent = true, maxAttempts = 3, timeout 10 min (TaskHandlerRegistry
 * bounds: 1..10 attempts, 30s..3600s).
 */
@Component
public class AnalyticsMetricRefreshTaskHandler implements TaskHandler {

    public static final String TASK_TYPE = "analytics.metric_refresh";
    private static final Duration TIMEOUT = Duration.ofMinutes(10);
    private static final int MAX_ATTEMPTS = 3;

    private final AnalyticsScheduledRefreshService refreshService;
    private final WorkspaceLookup workspaceLookup;
    private final JsonMapper jsonMapper;

    public AnalyticsMetricRefreshTaskHandler(
            AnalyticsScheduledRefreshService refreshService,
            WorkspaceLookup workspaceLookup,
            JsonMapper jsonMapper
    ) {
        this.refreshService = refreshService;
        this.workspaceLookup = workspaceLookup;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public TaskDescriptor descriptor() {
        return new TaskDescriptor(TASK_TYPE,
                "Refresh analytics metrics for the incremental window (4.10.7, sys.analytics.metric_refresh)",
                true, MAX_ATTEMPTS, TIMEOUT);
    }

    @Override
    public void validateConfig(JsonNode config) {
        resolveWindow(config);
    }

    @Override
    public TaskResult execute(TaskContext context) {
        UUID workspaceId = context.workspaceId();
        Window window;
        try {
            window = resolveWindow(context.config());
        } catch (RuntimeException exception) {
            return TaskResult.failure("INVALID_CONFIG", false, "config is invalid");
        }
        if (!workspaceLookup.isActive(workspaceId)) {
            Map<String, Object> output = new LinkedHashMap<>();
            output.put("reason", "WORKSPACE_INACTIVE");
            output.put("windowFrom", window.from().toString());
            output.put("windowTo", window.to().toString());
            return TaskResult.skipped(jsonMapper.valueToTree(output));
        }
        try {
            String idempotencyKey = context.taskRunId() == null ? null : "task:" + context.taskRunId();
            Outcome outcome = refreshService.refresh(
                    workspaceId, window.from(), window.to(), idempotencyKey);
            Map<String, Object> output = new LinkedHashMap<>();
            output.put("windowFrom", window.from().toString());
            output.put("windowTo", window.to().toString());
            if (outcome.run() != null) {
                output.put("runId", outcome.run().id().toString());
                output.put("triggerType", outcome.run().triggerType());
                output.put("status", outcome.run().status());
                output.put("daysTotal", outcome.run().daysTotal());
                output.put("daysSucceeded", outcome.run().daysSucceeded());
                output.put("daysFailed", outcome.run().daysFailed());
                output.put("rowsWritten", outcome.run().rowsWritten());
            }
            if (outcome.skipped()) {
                output.put("reason", outcome.reason());
                return TaskResult.skipped(jsonMapper.valueToTree(output));
            }
            if ("FAILED".equals(outcome.run().status())) {
                String summary = outcome.run().errorSummary() == null
                        ? "analytics refresh run failed" : outcome.run().errorSummary();
                return TaskResult.failure("ANALYTICS_REFRESH_FAILED", true, summary);
            }
            return TaskResult.success(jsonMapper.valueToTree(output));
        } catch (RuntimeException exception) {
            return TaskResult.failure(
                    "ANALYTICS_REFRESH_FAILED", true, exception.getClass().getSimpleName());
        }
    }

    private Window resolveWindow(JsonNode config) {
        if (config == null || config.isNull()) {
            return refreshService.incrementalWindow(AnalyticsScheduledRefreshService.DEFAULT_WINDOW_DAYS);
        }
        String dateFrom = text(config, "dateFrom");
        String dateTo = text(config, "dateTo");
        if (dateFrom != null || dateTo != null) {
            if (dateFrom == null || dateTo == null) {
                throw new IllegalArgumentException("dateFrom and dateTo must be provided together");
            }
            LocalDate from = LocalDate.parse(dateFrom);
            LocalDate to = LocalDate.parse(dateTo);
            if (from.isAfter(to)) {
                throw new IllegalArgumentException("dateFrom must not be after dateTo");
            }
            if (ChronoUnit.DAYS.between(from, to) + 1 > AnalyticsScheduledRefreshService.MAX_WINDOW_DAYS) {
                throw new IllegalArgumentException("window must not exceed 366 days");
            }
            return new Window(from, to);
        }
        int windowDays = AnalyticsScheduledRefreshService.DEFAULT_WINDOW_DAYS;
        JsonNode windowNode = config.get("windowDays");
        if (windowNode != null && windowNode.isNumber()) {
            windowDays = windowNode.asInt();
        } else if (windowNode != null && windowNode.isString()) {
            windowDays = Integer.parseInt(windowNode.asString().trim());
        } else if (windowNode != null && !windowNode.isNull()) {
            throw new IllegalArgumentException("windowDays must be a number");
        }
        if (windowDays < 1 || windowDays > AnalyticsScheduledRefreshService.MAX_TASK_WINDOW_DAYS) {
            throw new IllegalArgumentException("windowDays must be between 1 and 31");
        }
        return refreshService.incrementalWindow(windowDays);
    }

    private static String text(JsonNode config, String field) {
        JsonNode node = config.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        String value = node.asString();
        return value == null || value.isBlank() ? null : value.trim();
    }
}
