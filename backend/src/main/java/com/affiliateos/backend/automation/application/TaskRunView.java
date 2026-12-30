package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.domain.TaskRun;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public record TaskRunView(
        UUID id,
        UUID workspaceId,
        UUID scheduledJobId,
        String taskType,
        String trigger,
        String status,
        int attempts,
        int maxAttempts,
        Instant availableAt,
        Instant deadlineAt,
        String idempotencyKey,
        Instant startedAt,
        Instant finishedAt,
        String errorCode,
        String errorSummary,
        Map<String, Object> outputSummary,
        Instant createdAt,
        Instant updatedAt
) {
    public static TaskRunView from(TaskRun run) {
        return new TaskRunView(
                run.getId(),
                run.getWorkspaceId(),
                run.getScheduledJobId(),
                run.getTaskType(),
                run.getTrigger().name(),
                run.getStatus().name(),
                run.getAttempts(),
                run.getMaxAttempts(),
                run.getAvailableAt(),
                run.getDeadlineAt(),
                run.getIdempotencyKey(),
                run.getStartedAt(),
                run.getFinishedAt(),
                run.getErrorCode(),
                run.getErrorSummary(),
                run.getOutputSummary() == null ? null : new LinkedHashMap<>(run.getOutputSummary()),
                run.getCreatedAt(),
                run.getUpdatedAt()
        );
    }
}
