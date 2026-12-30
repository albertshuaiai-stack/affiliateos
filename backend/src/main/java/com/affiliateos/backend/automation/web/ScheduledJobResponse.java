package com.affiliateos.backend.automation.web;

import com.affiliateos.backend.automation.application.ScheduledJobView;

import java.time.Instant;
import java.util.UUID;

public record ScheduledJobResponse(
        UUID id,
        String taskKey,
        String taskType,
        String jobKind,
        String cronExpression,
        String timezone,
        Instant nextRunAt,
        String status,
        Instant lastRunAt,
        String lastStatus,
        String lastErrorCode
) {
    public static ScheduledJobResponse from(ScheduledJobView view) {
        return new ScheduledJobResponse(
                view.id(),
                view.taskKey(),
                view.taskType(),
                view.jobKind(),
                view.cronExpression(),
                view.timezone(),
                view.nextRunAt(),
                view.status(),
                view.lastRunAt(),
                view.lastStatus(),
                view.lastErrorCode()
        );
    }
}
