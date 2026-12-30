package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.application.runtime.QueueAdapter;
import com.affiliateos.backend.automation.application.runtime.WorkItem;
import com.affiliateos.backend.automation.domain.Backoff;
import com.affiliateos.backend.automation.domain.OutboxEventRecord;
import com.affiliateos.backend.automation.domain.OutboxEventStatus;
import com.affiliateos.backend.automation.infrastructure.OutboxEventRepository;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.random.RandomGenerator;

@Component
public class OutboxQueueAdapter implements QueueAdapter {

    private final OutboxEventRepository outboxEventRepository;
    private final AutomationWorkerProperties properties;
    private final JsonMapper jsonMapper;
    private final RandomGenerator random = RandomGenerator.getDefault();

    public OutboxQueueAdapter(
            OutboxEventRepository outboxEventRepository,
            AutomationWorkerProperties properties,
            JsonMapper jsonMapper
    ) {
        this.outboxEventRepository = outboxEventRepository;
        this.properties = properties;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public String queueName() {
        return "outbox";
    }

    @Override
    @Transactional
    public List<WorkItem> claimBatch(String workerId, int limit, Duration lease, Instant now) {
        List<OutboxEventRecord> events =
                outboxEventRepository.findClaimable(now, PageRequest.of(0, Math.max(1, limit)));
        List<WorkItem> items = new ArrayList<>();
        for (OutboxEventRecord event : events) {
            event.markProcessing(workerId, now, lease);
            outboxEventRepository.saveAndFlush(event);
            Map<String, Object> payload = event.getPayload();
            items.add(new WorkItem(
                    event.getId(),
                    event.getWorkspaceId(),
                    event.getEventType(),
                    event.getAttempts(),
                    properties.getOutboxMaxAttempts(),
                    null,
                    now.plus(lease),
                    payload == null ? jsonMapper.createObjectNode() : jsonMapper.valueToTree(payload),
                    event.getCreatedAt()
            ));
        }
        return items;
    }

    @Override
    @Transactional
    public void heartbeat(String workerId, Collection<UUID> workIds, Duration lease, Instant now) {
        for (UUID workId : workIds) {
            outboxEventRepository.findById(workId).ifPresent(event -> {
                event.extendLease(workerId, now.plus(lease));
                outboxEventRepository.saveAndFlush(event);
            });
        }
    }

    @Override
    @Transactional
    public void markSucceeded(UUID workId, Map<String, Object> outputSummary, Instant now) {
        outboxEventRepository.findById(workId).ifPresent(event -> {
            event.markDone(now);
            outboxEventRepository.saveAndFlush(event);
        });
    }

    @Override
    @Transactional
    public void markRetryOrDead(UUID workId, String errorCode, String errorSummary, boolean retryable, Instant now) {
        outboxEventRepository.findById(workId).ifPresent(event -> {
            int maxAttempts = properties.getOutboxMaxAttempts();
            if (retryable && event.getAttempts() < maxAttempts) {
                Duration delay = Backoff.nextDelay(
                        event.getAttempts(),
                        properties.getOutboxBackoffBase(),
                        properties.getOutboxBackoffCap(),
                        properties.getJitterRatio(),
                        random
                );
                event.markRetryOrDead(errorCode, errorSummary, now, delay, maxAttempts);
            } else {
                event.markRetryOrDead(errorCode, errorSummary, now, Duration.ZERO, maxAttempts);
            }
            outboxEventRepository.saveAndFlush(event);
        });
    }

    @Override
    @Transactional
    public int recoverExpired(String workerId, Instant now) {
        List<OutboxEventRecord> expired = outboxEventRepository.findExpiredLeases(now);
        int maxAttempts = properties.getOutboxMaxAttempts();
        for (OutboxEventRecord event : expired) {
            Duration delay = Backoff.nextDelay(
                    Math.max(1, event.getAttempts()),
                    properties.getOutboxBackoffBase(),
                    properties.getOutboxBackoffCap(),
                    properties.getJitterRatio(),
                    random
            );
            event.recoverExpired("TRANSIENT_FAILURE", "Outbox lease expired before delivery",
                    now, delay, maxAttempts);
            outboxEventRepository.saveAndFlush(event);
        }
        return expired.size();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Long> metrics(Instant now) {
        Map<String, Long> metrics = new LinkedHashMap<>();
        metrics.put("outbox.pending", outboxEventRepository.countByStatus(OutboxEventStatus.PENDING));
        metrics.put("outbox.failed", outboxEventRepository.countByStatus(OutboxEventStatus.FAILED));
        metrics.put("outbox.dead", outboxEventRepository.countByStatus(OutboxEventStatus.DEAD));
        metrics.put("outbox.processing", outboxEventRepository.countByStatus(OutboxEventStatus.PROCESSING));
        metrics.put("outbox.done", outboxEventRepository.countByStatus(OutboxEventStatus.DONE));
        Instant oldest = outboxEventRepository.findOldestPendingCreatedAt();
        metrics.put("outbox.oldestPendingAgeSeconds", oldest == null
                ? 0L
                : Math.max(0L, Duration.between(oldest, now).toSeconds()));
        return metrics;
    }
}
