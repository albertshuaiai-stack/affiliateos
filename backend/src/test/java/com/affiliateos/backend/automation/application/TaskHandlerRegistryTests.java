package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.api.TaskContext;
import com.affiliateos.backend.automation.api.TaskDescriptor;
import com.affiliateos.backend.automation.api.TaskHandler;
import com.affiliateos.backend.automation.api.TaskResult;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TaskHandlerRegistryTests {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static TaskHandler handler(
            String taskType,
            boolean idempotent,
            int maxAttempts,
            Duration timeout,
            String description
    ) {
        return new TaskHandler() {
            @Override
            public TaskDescriptor descriptor() {
                return new TaskDescriptor(taskType, description, idempotent, maxAttempts, timeout);
            }

            @Override
            public TaskResult execute(TaskContext context) {
                return TaskResult.success(JSON.createObjectNode());
            }
        };
    }

    @Test
    void registersValidHandlersAndExposesDescriptors() {
        TaskHandlerRegistry registry = new TaskHandlerRegistry(List.of(
                handler("commission.sync_conversions", true, 3, Duration.ofSeconds(900), "Commission sync"),
                handler("analytics.metric_refresh", true, 3, Duration.ofSeconds(900), "Metric refresh")
        ));
        assertEquals(2, registry.taskTypes().size());
        assertTrue(registry.taskTypes().contains("commission.sync_conversions"));
        assertEquals(3, registry.require("commission.sync_conversions").descriptor().maxAttempts());
        assertTrue(registry.find("missing.task").isEmpty());
        assertThrows(IllegalStateException.class, () -> registry.require("missing.task"));
        assertEquals(Duration.ofSeconds(900), registry.descriptors().get("analytics.metric_refresh").timeout());
    }

    @Test
    void emptyRegistryIsAllowed() {
        TaskHandlerRegistry registry = new TaskHandlerRegistry(List.of());
        assertTrue(registry.taskTypes().isEmpty());
    }

    @Test
    void rejectsDuplicateTaskTypes() {
        IllegalStateException exception = assertThrows(IllegalStateException.class, () -> new TaskHandlerRegistry(List.of(
                handler("commission.sync_conversions", true, 3, Duration.ofSeconds(900), "One"),
                handler("commission.sync_conversions", true, 3, Duration.ofSeconds(900), "Two")
        )));
        assertTrue(exception.getMessage().contains("Duplicate taskType"));
    }

    @Test
    void rejectsNonIdempotentHandlers() {
        IllegalStateException exception = assertThrows(IllegalStateException.class, () -> new TaskHandlerRegistry(List.of(
                handler("commission.sync_conversions", false, 3, Duration.ofSeconds(900), "Not idempotent")
        )));
        assertTrue(exception.getMessage().contains("idempotent"));
    }

    @Test
    void rejectsInvalidAttemptAndTimeoutBounds() {
        assertThrows(IllegalStateException.class, () -> new TaskHandlerRegistry(List.of(
                handler("commission.sync_conversions", true, 0, Duration.ofSeconds(900), "Bad attempts"))));
        assertThrows(IllegalStateException.class, () -> new TaskHandlerRegistry(List.of(
                handler("commission.sync_conversions", true, 11, Duration.ofSeconds(900), "Bad attempts"))));
        assertThrows(IllegalStateException.class, () -> new TaskHandlerRegistry(List.of(
                handler("commission.sync_conversions", true, 3, Duration.ofSeconds(29), "Bad timeout"))));
        assertThrows(IllegalStateException.class, () -> new TaskHandlerRegistry(List.of(
                handler("commission.sync_conversions", true, 3, Duration.ofSeconds(3601), "Bad timeout"))));
        assertThrows(IllegalStateException.class, () -> new TaskHandlerRegistry(List.of(
                handler("commission.sync_conversions", true, 3, null, "Bad timeout"))));
    }

    @Test
    void rejectsInvalidTaskTypeFormatsAndBlankDescriptions() {
        for (String invalid : List.of("Commission.sync", "nodot", "commission.sync-conversions", "commission..sync")) {
            assertThrows(IllegalStateException.class, () -> new TaskHandlerRegistry(List.of(
                    handler(invalid, true, 3, Duration.ofSeconds(900), "Bad type"))));
        }
        assertThrows(IllegalStateException.class, () -> new TaskHandlerRegistry(List.of(
                handler("commission.sync_conversions", true, 3, Duration.ofSeconds(900), "   "))));
    }

    @Test
    void validatesConfigThroughTheRegisteredHandler() {
        TaskHandler strict = new TaskHandler() {
            @Override
            public TaskDescriptor descriptor() {
                return new TaskDescriptor("commission.sync_conversions", "Strict", true, 3, Duration.ofSeconds(900));
            }

            @Override
            public TaskResult execute(TaskContext context) {
                return TaskResult.success(JSON.createObjectNode());
            }

            @Override
            public void validateConfig(JsonNode config) {
                if (config == null || !config.has("dateFrom")) {
                    throw new IllegalArgumentException("dateFrom is required");
                }
            }
        };
        TaskHandlerRegistry registry = new TaskHandlerRegistry(List.of(strict));
        registry.validateConfig("commission.sync_conversions", JSON.createObjectNode().put("dateFrom", "2026-01-01"));
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> registry.validateConfig("commission.sync_conversions", JSON.createObjectNode()));
        assertTrue(exception.getMessage().contains("Invalid task config"));
        assertThrows(IllegalStateException.class,
                () -> registry.validateConfig("unknown.task_type", JSON.createObjectNode()));
    }
}
