package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.api.TaskContext;
import com.affiliateos.backend.automation.api.TaskHandler;
import com.affiliateos.backend.automation.api.TaskResult;
import com.affiliateos.backend.automation.application.runtime.WorkItem;
import com.affiliateos.backend.automation.application.runtime.WorkOutcome;
import com.affiliateos.backend.automation.application.runtime.WorkProcessor;

import org.springframework.stereotype.Component;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Component
public class TaskWorkProcessor implements WorkProcessor {

    private static final int MAX_OUTPUT_BYTES = 2048;
    private static final int MAX_ERROR_SUMMARY = 500;

    private final TaskHandlerRegistry registry;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public TaskWorkProcessor(TaskHandlerRegistry registry, JsonMapper jsonMapper, Clock clock) {
        this.registry = registry;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Override
    public WorkOutcome process(WorkItem item) {
        Optional<TaskHandler> handlerOptional = registry.find(item.type());
        if (handlerOptional.isEmpty()) {
            return WorkOutcome.failure(
                    "PERMANENT_FAILURE", false,
                    "No task handler is registered for task type " + item.type());
        }
        TaskHandler handler = handlerOptional.get();
        JsonNode config = item.input() == null ? jsonMapper.createObjectNode() : item.input();
        TaskContext context = new TaskContext(
                item.id(),
                item.workspaceId(),
                item.type(),
                config,
                item.attempt(),
                item.maxAttempts(),
                item.deadlineAt(),
                item.idempotencyKey()
        );
        TaskResult result;
        try {
            result = handler.execute(context);
        } catch (RuntimeException | Error exception) {
            return WorkOutcome.failure(
                    "HANDLER_UNEXPECTED", false,
                    "Handler threw an unexpected exception (" + exception.getClass().getSimpleName() + ")");
        }
        if (item.deadlineAt() != null && clock.instant().isAfter(item.deadlineAt())) {
            return WorkOutcome.failure("TIMEOUT", true, "Task execution exceeded its deadline");
        }
        if (result == null) {
            return WorkOutcome.failure("HANDLER_UNEXPECTED", false, "Handler returned no result");
        }
        return switch (result.status()) {
            case SUCCEEDED -> WorkOutcome.success(summarize(result.outputSummary(), false));
            case SKIPPED -> WorkOutcome.skipped(summarize(result.outputSummary(), true));
            case FAILED -> WorkOutcome.failure(
                    normalizeErrorCode(result.errorCode()),
                    result.retryable(),
                    truncate(result.errorSummary(), MAX_ERROR_SUMMARY));
        };
    }

    private Map<String, Object> summarize(JsonNode outputSummary, boolean skipped) {
        Map<String, Object> summary = new LinkedHashMap<>();
        if (outputSummary != null && outputSummary.isObject()) {
            summary.putAll(jsonMapper.convertValue(outputSummary, new TypeReference<Map<String, Object>>() {
            }));
        } else if (outputSummary != null && !outputSummary.isNull()) {
            summary.put("value", jsonMapper.convertValue(outputSummary, Object.class));
        }
        if (skipped) {
            summary.put("skipped", true);
        }
        try {
            String json = jsonMapper.writeValueAsString(summary);
            if (json.getBytes(StandardCharsets.UTF_8).length > MAX_OUTPUT_BYTES) {
                return Map.of("truncated", true);
            }
        } catch (RuntimeException exception) {
            return Map.of("truncated", true);
        }
        return summary;
    }

    private static String normalizeErrorCode(String errorCode) {
        if (errorCode == null || errorCode.isBlank()) {
            return "PERMANENT_FAILURE";
        }
        String normalized = errorCode.trim().toUpperCase(Locale.ROOT);
        return normalized.length() <= 60 ? normalized : normalized.substring(0, 60);
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
