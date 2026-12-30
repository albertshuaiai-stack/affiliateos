package com.affiliateos.backend.automation.web;

import com.affiliateos.backend.automation.application.TaskRunView;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record TaskRunDetailResponse(
        UUID id,
        String taskType,
        String trigger,
        String status,
        int attempts,
        int maxAttempts,
        UUID scheduledJobId,
        Instant startedAt,
        Instant finishedAt,
        String errorCode,
        String errorSummary,
        Instant availableAt,
        Instant deadlineAt,
        Map<String, Object> outputSummary
) {
    public static TaskRunDetailResponse from(TaskRunView view) {
        return new TaskRunDetailResponse(
                view.id(),
                view.taskType(),
                view.trigger(),
                view.status(),
                view.attempts(),
                view.maxAttempts(),
                view.scheduledJobId(),
                view.startedAt(),
                view.finishedAt(),
                view.errorCode(),
                view.errorSummary(),
                view.availableAt(),
                view.deadlineAt(),
                view.outputSummary()
        );
    }
}
