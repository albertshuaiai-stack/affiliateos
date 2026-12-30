package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.api.TaskHandler;
import com.affiliateos.backend.automation.domain.ScheduledJob;
import com.affiliateos.backend.automation.domain.ScheduledJobKind;
import com.affiliateos.backend.automation.domain.TaskRun;
import com.affiliateos.backend.automation.domain.TaskTrigger;
import com.affiliateos.backend.automation.infrastructure.ScheduledJobRepository;
import com.affiliateos.backend.automation.infrastructure.TaskRunRepository;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Turns due scheduled jobs into task runs. Runs are created with a
 * deterministic idempotency key (jobId:scheduledAtEpochSecond for CRON,
 * jobId:once for ONE_OFF) so duplicate ticks never create duplicate runs.
 */
@Service
public class ScheduledJobMaterializer {

    public record MaterializeResult(int jobsDue, int runsCreated, int runsSkipped) {
    }

    private final ScheduledJobRepository scheduledJobRepository;
    private final TaskRunRepository taskRunRepository;
    private final TaskHandlerRegistry handlerRegistry;
    private final AutomationWorkerProperties properties;
    private final Clock clock;

    public ScheduledJobMaterializer(
            ScheduledJobRepository scheduledJobRepository,
            TaskRunRepository taskRunRepository,
            TaskHandlerRegistry handlerRegistry,
            AutomationWorkerProperties properties,
            Clock clock
    ) {
        this.scheduledJobRepository = scheduledJobRepository;
        this.taskRunRepository = taskRunRepository;
        this.handlerRegistry = handlerRegistry;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public MaterializeResult materializeOnce() {
        Instant now = clock.instant();
        int batchSize = Math.max(1, Math.min(properties.getBatchSize(), 20));
        List<ScheduledJob> jobs = scheduledJobRepository.findDue(now, PageRequest.of(0, batchSize));
        int created = 0;
        int skipped = 0;
        for (ScheduledJob job : jobs) {
            if (job.getJobKind() == ScheduledJobKind.ONE_OFF) {
                Optional<TaskHandler> oneOffHandler = handlerRegistry.find(job.getTaskType());
                if (oneOffHandler.isEmpty()) {
                    job.recordError("HANDLER_NOT_FOUND",
                            "No task handler is registered for task type " + job.getTaskType());
                    job.markFailed(now);
                    scheduledJobRepository.saveAndFlush(job);
                    continue;
                }
                String key = job.getId() + ":once";
                if (taskRunRepository.existsByWorkspaceIdAndIdempotencyKey(job.getWorkspaceId(), key)) {
                    skipped++;
                } else {
                    int maxAttempts = Math.max(1, Math.min(oneOffHandler.get().descriptor().maxAttempts(), 10));
                    taskRunRepository.save(TaskRun.createScheduled(
                            job.getWorkspaceId(), job.getId(), job.getTaskType(),
                            TaskTrigger.SCHEDULE, maxAttempts, key, now));
                    created++;
                }
                job.recordRun(now, "PENDING");
                job.markCompleted(now);
                scheduledJobRepository.saveAndFlush(job);
                continue;
            }

            Optional<TaskHandler> handler = handlerRegistry.find(job.getTaskType());
            SchedulePolicy.Plan plan = SchedulePolicy.planCron(job, now, properties.getMisfireGrace());
            if (handler.isEmpty()) {
                job.recordError("HANDLER_NOT_FOUND",
                        "No task handler is registered for task type " + job.getTaskType());
                job.advanceNextRun(plan.nextRunAt());
                scheduledJobRepository.saveAndFlush(job);
                continue;
            }
            int maxAttempts = Math.max(1, Math.min(handler.get().descriptor().maxAttempts(), 10));
            boolean anyTriggered = false;
            for (Instant scheduledAt : plan.triggers()) {
                String key = job.getId() + ":" + scheduledAt.getEpochSecond();
                if (taskRunRepository.existsByWorkspaceIdAndIdempotencyKey(job.getWorkspaceId(), key)) {
                    skipped++;
                    continue;
                }
                taskRunRepository.save(TaskRun.createScheduled(
                        job.getWorkspaceId(), job.getId(), job.getTaskType(),
                        TaskTrigger.SCHEDULE, maxAttempts, key, now));
                created++;
                anyTriggered = true;
            }
            if (anyTriggered) {
                job.recordRun(now, "PENDING");
                job.clearError();
            }
            job.advanceNextRun(plan.nextRunAt());
            scheduledJobRepository.saveAndFlush(job);
        }
        return new MaterializeResult(jobs.size(), created, skipped);
    }
}
