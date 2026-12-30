package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.api.TaskContext;
import com.affiliateos.backend.automation.api.TaskHandler;
import com.affiliateos.backend.automation.api.TaskResult;
import com.affiliateos.backend.automation.application.runtime.WorkItem;
import com.affiliateos.backend.automation.application.runtime.WorkOutcome;
import com.affiliateos.backend.automation.application.runtime.WorkProcessor;

import jakarta.annotation.PreDestroy;

import org.springframework.stereotype.Component;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public class TaskWorkProcessor implements WorkProcessor {

    private static final int MAX_OUTPUT_BYTES = 2048;
    private static final int MAX_ERROR_SUMMARY = 500;

    private static final int HANDLER_POOL_SIZE = 4;
    private static final int HANDLER_QUEUE_CAPACITY = 64;

    private final TaskHandlerRegistry registry;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final AtomicInteger handlerThreadCounter = new AtomicInteger();
    // R2: bounded pool + bounded queue (no unbounded cached pool); saturation is a retryable failure.
    private final ExecutorService handlerExecutor = new java.util.concurrent.ThreadPoolExecutor(
            HANDLER_POOL_SIZE, HANDLER_POOL_SIZE, 60L, TimeUnit.SECONDS,
            new java.util.concurrent.ArrayBlockingQueue<>(HANDLER_QUEUE_CAPACITY),
            runnable -> {
                Thread thread = new Thread(runnable,
                        "automation-task-handler-" + handlerThreadCounter.incrementAndGet());
                thread.setDaemon(true);
                return thread;
            },
            new java.util.concurrent.ThreadPoolExecutor.AbortPolicy());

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

        long timeoutMillis = Long.MAX_VALUE;
        if (item.deadlineAt() != null) {
            Duration remaining = Duration.between(clock.instant(), item.deadlineAt());
            if (remaining.isNegative() || remaining.isZero()) {
                return WorkOutcome.failure("TIMEOUT", true, "Task execution exceeded its deadline");
            }
            timeoutMillis = Math.max(1L, remaining.toMillis());
        }

        TaskResult result;
        Future<TaskResult> future;
        try {
            future = handlerExecutor.submit(() -> handler.execute(context));
        } catch (java.util.concurrent.RejectedExecutionException exception) {
            return WorkOutcome.failure("TRANSIENT_FAILURE", true, "Task handler capacity is exhausted");
        }
        try {
            result = timeoutMillis == Long.MAX_VALUE
                    ? future.get()
                    : future.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException exception) {
            future.cancel(true);
            return WorkOutcome.failure("TIMEOUT", true, "Task execution exceeded its deadline");
        } catch (InterruptedException exception) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            return WorkOutcome.failure("TRANSIENT_FAILURE", true, "Task execution was interrupted");
        } catch (ExecutionException exception) {
            Throwable cause = exception.getCause() == null ? exception : exception.getCause();
            return WorkOutcome.failure(
                    "HANDLER_UNEXPECTED", false,
                    "Handler threw an unexpected exception (" + cause.getClass().getSimpleName() + ")");
        } catch (RuntimeException exception) {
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

    @PreDestroy
    public void close() {
        handlerExecutor.shutdownNow();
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
                Map<String, Object> truncated = new LinkedHashMap<>();
                truncated.put("truncated", true);
                if (skipped) {
                    truncated.put("skipped", true);
                }
                return truncated;
            }
        } catch (RuntimeException exception) {
            Map<String, Object> truncated = new LinkedHashMap<>();
            truncated.put("truncated", true);
            if (skipped) {
                truncated.put("skipped", true);
            }
            return truncated;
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
