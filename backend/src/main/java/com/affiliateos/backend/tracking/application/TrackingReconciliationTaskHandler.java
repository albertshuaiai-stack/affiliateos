package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.automation.api.TaskContext;
import com.affiliateos.backend.automation.api.TaskDescriptor;
import com.affiliateos.backend.automation.api.TaskHandler;
import com.affiliateos.backend.automation.api.TaskResult;
import com.affiliateos.backend.tracking.application.TrackingViews.FreshnessScanResult;
import com.affiliateos.backend.tracking.application.TrackingViews.ReconciliationRunView;
import com.affiliateos.backend.tracking.domain.ReconciliationTrigger;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 4.9 TaskHandler for the daily tracking reconciliation job
 * (taskType tracking.reconciliation.recompute, catalog key
 * sys.tracking_reconciliation). Config: optional dateFrom/dateTo (ISO dates,
 * inclusive) or windowDays (1..31, default 2): window ends yesterday (UTC) and
 * spans windowDays days. Idempotent: snapshots are as_of rows and the freshness
 * scan is idempotent per account/day.
 */
@Component
public class TrackingReconciliationTaskHandler implements TaskHandler {

    public static final String TASK_TYPE = "tracking.reconciliation.recompute";
    private static final Duration TIMEOUT = Duration.ofMinutes(5);

    private final FreshnessService freshnessService;
    private final ReconciliationService reconciliationService;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public TrackingReconciliationTaskHandler(
            FreshnessService freshnessService,
            ReconciliationService reconciliationService,
            JsonMapper jsonMapper,
            Clock clock
    ) {
        this.freshnessService = freshnessService;
        this.reconciliationService = reconciliationService;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Override
    public TaskDescriptor descriptor() {
        return new TaskDescriptor(TASK_TYPE,
                "Scan Google Ads feed freshness and recompute tracking reconciliation snapshots (4.6)",
                true, 3, TIMEOUT);
    }

    @Override
    public TaskResult execute(TaskContext context) {
        UUID workspaceId = context.workspaceId();
        Instant now = clock.instant();
        JsonNode config = context.config() == null ? jsonMapper.createObjectNode() : context.config();
        LocalDate from;
        LocalDate to;
        try {
            String dateFrom = text(config, "dateFrom");
            String dateTo = text(config, "dateTo");
            if (dateFrom != null || dateTo != null) {
                if (dateFrom == null || dateTo == null) {
                    return TaskResult.failure("INVALID_CONFIG", false, "dateFrom and dateTo must be provided together");
                }
                from = LocalDate.parse(dateFrom);
                to = LocalDate.parse(dateTo);
                if (from.isAfter(to)) {
                    return TaskResult.failure("INVALID_CONFIG", false, "dateFrom must not be after dateTo");
                }
            } else {
                int windowDays = 2;
                JsonNode windowNode = config.get("windowDays");
                if (windowNode != null && windowNode.isNumber()) {
                    windowDays = windowNode.asInt();
                } else if (windowNode != null && windowNode.isString()) {
                    windowDays = Integer.parseInt(windowNode.asString().trim());
                }
                if (windowDays < 1 || windowDays > 31) {
                    return TaskResult.failure("INVALID_CONFIG", false, "windowDays must be between 1 and 31");
                }
                to = LocalDate.now(clock.withZone(ZoneOffset.UTC)).minusDays(1);
                from = to.minusDays(windowDays - 1L);
            }
        } catch (RuntimeException exception) {
            return TaskResult.failure("INVALID_CONFIG", false, "config is invalid");
        }
        try {
            FreshnessScanResult freshness = freshnessService.scan(workspaceId);
            ReconciliationRunView run = reconciliationService.recompute(
                    workspaceId, from, to, ReconciliationTrigger.SCHEDULED, now);
            Map<String, Object> output = new LinkedHashMap<>();
            output.put("runId", run.runId().toString());
            output.put("windowFrom", from.toString());
            output.put("windowTo", to.toString());
            output.put("cells", run.cellCount());
            output.put("flagged", run.flaggedCount());
            output.put("freshnessScanned", freshness.scanned());
            output.put("freshnessFresh", freshness.fresh());
            output.put("freshnessStale", freshness.stale());
            output.put("freshnessDisconnected", freshness.disconnected());
            output.put("freshnessUnknown", freshness.unknown());
            return TaskResult.success(jsonMapper.valueToTree(output));
        } catch (RuntimeException exception) {
            return TaskResult.failure("TRACKING_RECONCILIATION_FAILED", true, exception.getClass().getSimpleName());
        }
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
