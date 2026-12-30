package com.affiliateos.backend.automation.api;

import tools.jackson.databind.JsonNode;

public record TaskResult(
        TaskStatus status,
        boolean retryable,
        String errorCode,
        String errorSummary,
        JsonNode outputSummary
) {
    public static TaskResult success(JsonNode outputSummary) {
        return new TaskResult(TaskStatus.SUCCEEDED, false, null, null, outputSummary);
    }

    public static TaskResult skipped(JsonNode outputSummary) {
        return new TaskResult(TaskStatus.SKIPPED, false, null, null, outputSummary);
    }

    public static TaskResult failure(String errorCode, boolean retryable, String errorSummary) {
        return new TaskResult(TaskStatus.FAILED, retryable, errorCode, errorSummary, null);
    }
}
