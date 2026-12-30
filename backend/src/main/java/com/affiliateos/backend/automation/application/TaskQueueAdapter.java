package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.api.TaskHandler;
import com.affiliateos.backend.automation.application.runtime.QueueAdapter;
import com.affiliateos.backend.automation.application.runtime.WorkItem;
import com.affiliateos.backend.automation.domain.Backoff;
import com.affiliateos.backend.automation.domain.TaskRun;
import com.affiliateos.backend.automation.domain.TaskRunStatus;
import com.affiliateos.backend.automation.infrastructure.ScheduledJobRepository;
import com.affiliateos.backend.automation.infrastructure.TaskRunRepository;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.random.RandomGenerator;

@Component
public class TaskQueueAdapter implements QueueAdapter {

    private final TaskRunRepository taskRunRepository;
    private final ScheduledJobRepository scheduledJobRepository;
    private final TaskHandlerRegistry handlerRegistry;
    private final AutomationWorkerProperties properties;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final RandomGenerator random = RandomGenerator.getDefault();

    public TaskQueueAdapter(
            TaskRunRepository taskRunRepository,
            ScheduledJobRepository scheduledJobRepository,
            TaskHandlerRegistry handlerRegistry,
            AutomationWorkerProperties properties,
            JsonMapper jsonMapper,
            Clock clock
    ) {
        this.taskRunRepository = taskRunRepository;
        this.scheduledJobRepository = scheduledJobRepository;
        this.handlerRegistry = handlerRegistry;
        this.properties = properties;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Override
    public String queueName() {
        return "tasks";
    }

    @Override
    @Transactional
    public List<WorkItem> claimBatch(String workerId, int limit, Duration lease, Instant now) {
        List<TaskRun> runs = taskRunRepository.findClaimable(now, PageRequest.of(0, Math.max(1, limit)));
        List<WorkItem> items = new ArrayList<>();
        for (TaskRun run : runs) {
            Optional<TaskHandler> handler = handlerRegistry.find(run.getTaskType());
            Duration timeout = handler.map(value -> value.descriptor().timeout()).orElse(Duration.ofSeconds(60));
            run.markClaimed(workerId, now, lease, now.plus(timeout));
            taskRunRepository.saveAndFlush(run);
            items.add(new WorkItem(
                    run.getId(),
                    run.getWorkspaceId(),
                    run.getTaskType(),
                    run.getAttempts(),
                    run.getMaxAttempts(),
                    run.getIdempotencyKey(),
                    run.getDeadlineAt(),
                    taskConfig(run),
                    run.getCreatedAt()
            ));
        }
        return items;
    }

    private JsonNode taskConfig(TaskRun run) {
        if (run.getScheduledJobId() == null) {
            return jsonMapper.createObjectNode();
        }
        return scheduledJobRepository.findById(run.getScheduledJobId())
                .map(job -> {
                    Map<String, Object> config = job.getTaskConfig();
                    return config == null
                            ? jsonMapper.createObjectNode()
                            : jsonMapper.valueToTree(config);
                })
                .orElseGet(jsonMapper::createObjectNode);
    }

    @Override
    @Transactional
    public void heartbeat(String workerId, Collection<UUID> workIds, Duration lease, Instant now) {
        for (UUID workId : workIds) {
            taskRunRepository.findById(workId).ifPresent(run -> {
                run.extendLease(workerId, now.plus(lease));
                taskRunRepository.saveAndFlush(run);
            });
        }
    }

    @Override
    @Transactional
    public void markSucceeded(UUID workId, Map<String, Object> outputSummary, Instant now) {
        taskRunRepository.findById(workId).ifPresent(run -> {
            run.markSucceeded(outputSummary, now);
            taskRunRepository.saveAndFlush(run);
            recordJobStatus(run, now);
        });
    }

    @Override
    @Transactional
    public void markRetryOrDead(UUID workId, String errorCode, String errorSummary, boolean retryable, Instant now) {
        taskRunRepository.findById(workId).ifPresent(run -> {
            if (retryable && run.getAttempts() < run.getMaxAttempts()) {
                Duration delay = Backoff.nextDelay(
                        run.getAttempts(),
                        properties.getTaskBackoffBase(),
                        properties.getTaskBackoffCap(),
                        properties.getJitterRatio(),
                        random
                );
                run.markRetry(errorCode, errorSummary, now.plus(delay));
            } else {
                run.markDead(errorCode, errorSummary, now);
            }
            taskRunRepository.saveAndFlush(run);
            recordJobStatus(run, now);
        });
    }

    @Override
    @Transactional
    public int recoverExpired(String workerId, Instant now) {
        List<TaskRun> expired = taskRunRepository.findExpiredLeases(now);
        for (TaskRun run : expired) {
            if (run.getAttempts() >= run.getMaxAttempts()) {
                run.markDead("TIMEOUT", "Worker lease expired before completion", now);
            } else {
                Duration delay = Backoff.nextDelay(
                        run.getAttempts(),
                        properties.getTaskBackoffBase(),
                        properties.getTaskBackoffCap(),
                        properties.getJitterRatio(),
                        random
                );
                run.markRetry("TIMEOUT", "Worker lease expired before completion", now.plus(delay));
            }
            taskRunRepository.saveAndFlush(run);
            recordJobStatus(run, now);
        }
        return expired.size();
    }

    private void recordJobStatus(TaskRun run, Instant now) {
        if (run.getScheduledJobId() == null) {
            return;
        }
        scheduledJobRepository.findById(run.getScheduledJobId()).ifPresent(job -> {
            job.recordRun(now, run.getStatus().name());
            scheduledJobRepository.saveAndFlush(job);
        });
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Long> metrics(Instant now) {
        Map<String, Long> metrics = new LinkedHashMap<>();
        metrics.put("tasks.pending", taskRunRepository.countByStatus(TaskRunStatus.PENDING));
        metrics.put("tasks.failed", taskRunRepository.countByStatus(TaskRunStatus.FAILED));
        metrics.put("tasks.dead", taskRunRepository.countByStatus(TaskRunStatus.DEAD));
        metrics.put("tasks.running", taskRunRepository.countByStatus(TaskRunStatus.RUNNING));
        metrics.put("tasks.succeeded", taskRunRepository.countByStatus(TaskRunStatus.SUCCEEDED));
        Instant oldest = taskRunRepository.findOldestPendingCreatedAt();
        metrics.put("tasks.oldestPendingAgeSeconds", oldest == null
                ? 0L
                : Math.max(0L, Duration.between(oldest, now).toSeconds()));
        return metrics;
    }
}
