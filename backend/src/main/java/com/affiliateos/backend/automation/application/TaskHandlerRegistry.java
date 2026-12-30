package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.api.TaskDescriptor;
import com.affiliateos.backend.automation.api.TaskHandler;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Collects all TaskHandler beans at startup and fails fast on an invalid
 * registration (taskType format/uniqueness, non-idempotent handlers, bad
 * attempts/timeout bounds). No reflective scanning and no user-configurable
 * handlers exist in Phase 1.
 */
@Component
public class TaskHandlerRegistry {

    private static final Pattern TASK_TYPE_PATTERN = Pattern.compile("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$");
    private static final Duration MIN_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration MAX_TIMEOUT = Duration.ofSeconds(3600);

    private final Map<String, TaskHandler> handlers;

    public TaskHandlerRegistry(List<TaskHandler> taskHandlers) {
        Map<String, TaskHandler> registered = new TreeMap<>();
        if (taskHandlers != null) {
            for (TaskHandler handler : taskHandlers) {
                if (handler == null) {
                    throw new IllegalStateException("Task handler bean must not be null");
                }
                TaskDescriptor descriptor = handler.descriptor();
                if (descriptor == null) {
                    throw new IllegalStateException("Task handler " + handler.getClass().getName() + " has no descriptor");
                }
                String taskType = descriptor.taskType();
                if (taskType == null || !TASK_TYPE_PATTERN.matcher(taskType).matches()) {
                    throw new IllegalStateException("Invalid taskType '" + taskType + "' in "
                            + handler.getClass().getName());
                }
                if (registered.containsKey(taskType)) {
                    throw new IllegalStateException("Duplicate taskType '" + taskType + "' registered by "
                            + registered.get(taskType).getClass().getName() + " and " + handler.getClass().getName());
                }
                if (!descriptor.idempotent()) {
                    throw new IllegalStateException("Task handler '" + taskType
                            + "' must be idempotent (Phase 1 contract requires idempotent=true)");
                }
                if (descriptor.maxAttempts() < 1 || descriptor.maxAttempts() > 10) {
                    throw new IllegalStateException("Task handler '" + taskType
                            + "' maxAttempts must be between 1 and 10");
                }
                Duration timeout = descriptor.timeout();
                if (timeout == null || timeout.compareTo(MIN_TIMEOUT) < 0 || timeout.compareTo(MAX_TIMEOUT) > 0) {
                    throw new IllegalStateException("Task handler '" + taskType
                            + "' timeout must be between 30s and 3600s");
                }
                if (descriptor.description() == null || descriptor.description().isBlank()) {
                    throw new IllegalStateException("Task handler '" + taskType + "' must have a description");
                }
                registered.put(taskType, handler);
            }
        }
        this.handlers = Collections.unmodifiableMap(new LinkedHashMap<>(registered));
    }

    public Optional<TaskHandler> find(String taskType) {
        return Optional.ofNullable(taskType == null ? null : handlers.get(taskType));
    }

    public TaskHandler require(String taskType) {
        return find(taskType).orElseThrow(() ->
                new IllegalStateException("No task handler registered for taskType '" + taskType + "'"));
    }

    public Set<String> taskTypes() {
        return handlers.keySet();
    }

    public Map<String, TaskDescriptor> descriptors() {
        Map<String, TaskDescriptor> result = new TreeMap<>();
        handlers.forEach((key, value) -> result.put(key, value.descriptor()));
        return Collections.unmodifiableMap(result);
    }

    public void validateConfig(String taskType, JsonNode config) {
        TaskHandler handler = require(taskType);
        try {
            handler.validateConfig(config);
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Invalid task config for '" + taskType + "': " + exception.getMessage());
        }
    }
}
