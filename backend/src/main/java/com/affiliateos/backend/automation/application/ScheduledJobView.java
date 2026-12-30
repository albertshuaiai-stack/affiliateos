package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.domain.ScheduledJob;

import java.time.Instant;
import java.util.UUID;

public record ScheduledJobView(
        UUID id,
        String taskKey,
        String taskType,
        String jobKind,
        String cronExpression,
        String timezone,
        Instant runAt,
        String misfirePolicy,
        Instant nextRunAt,
        String status,
        Instant lastRunAt,
        String lastStatus,
        String lastErrorCode,
        Instant createdAt,
        Instant updatedAt
) {
    public static ScheduledJobView from(ScheduledJob job) {
        return new ScheduledJobView(
                job.getId(),
                job.getTaskKey(),
                job.getTaskType(),
                job.getJobKind().name(),
                job.getCronExpression(),
                job.getTimezone(),
                job.getRunAt(),
                job.getMisfirePolicy().name(),
                job.getNextRunAt(),
                job.getStatus().name(),
                job.getLastRunAt(),
                job.getLastStatus(),
                job.getLastErrorCode(),
                job.getCreatedAt(),
                job.getUpdatedAt()
        );
    }
}
