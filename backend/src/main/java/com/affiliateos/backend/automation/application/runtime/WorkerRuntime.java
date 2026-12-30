package com.affiliateos.backend.automation.application.runtime;

import com.affiliateos.backend.automation.application.AutomationWorkerProperties;
import com.affiliateos.backend.automation.domain.TaskErrorCategory;

import jakarta.annotation.PreDestroy;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Generic worker loop: recover expired leases, claim a batch, execute each
 * work item outside any long database lock, then mark success/retry/dead.
 * A background heartbeat extends leases of in-flight items.
 */
public class WorkerRuntime {

    public record TickResult(
            String queue,
            int recovered,
            int claimed,
            int succeeded,
            int retried,
            int dead,
            Instant tickedAt
    ) {
    }

    private final QueueAdapter adapter;
    private final WorkProcessor processor;
    private final AutomationWorkerProperties properties;
    private final Clock clock;
    private final String workerId;
    private final Set<UUID> inFlight = ConcurrentHashMap.newKeySet();
    private final AtomicLong totalClaimed = new AtomicLong();
    private final AtomicLong totalSucceeded = new AtomicLong();
    private final AtomicLong totalRetried = new AtomicLong();
    private final AtomicLong totalDead = new AtomicLong();
    private final AtomicLong totalRecovered = new AtomicLong();
    private final AtomicLong totalTicks = new AtomicLong();
    private ScheduledExecutorService heartbeatExecutor;

    public WorkerRuntime(
            String workerId,
            QueueAdapter adapter,
            WorkProcessor processor,
            AutomationWorkerProperties properties,
            Clock clock
    ) {
        this.workerId = workerId;
        this.adapter = adapter;
        this.processor = processor;
        this.properties = properties;
        this.clock = clock;
    }

    public String workerId() {
        return workerId;
    }

    public String queueName() {
        return adapter.queueName();
    }

    public TickResult tick() {
        Instant now = clock.instant();
        ensureHeartbeat();
        int recovered = adapter.recoverExpired(workerId, now);
        totalRecovered.addAndGet(recovered);

        int batchSize = Math.max(1, Math.min(properties.getBatchSize(), 20));
        List<WorkItem> items = adapter.claimBatch(workerId, batchSize, properties.getLease(), now);
        int succeeded = 0;
        int retried = 0;
        int dead = 0;
        for (WorkItem item : items) {
            inFlight.add(item.id());
            try {
                WorkOutcome outcome;
                try {
                    outcome = processor.process(item);
                } catch (RuntimeException | Error exception) {
                    outcome = WorkOutcome.failure(
                            "HANDLER_UNEXPECTED", false,
                            "Worker failed to process the work item (" + exception.getClass().getSimpleName() + ")");
                }
                Instant after = clock.instant();
                if (outcome.isSuccess()) {
                    adapter.markSucceeded(item.id(), outcome.outputSummary(), after);
                    succeeded++;
                } else {
                    boolean effectiveRetryable =
                            TaskErrorCategory.effectiveRetryable(outcome.errorCode(), outcome.retryable());
                    adapter.markRetryOrDead(item.id(), outcome.errorCode(), outcome.errorSummary(),
                            effectiveRetryable, after);
                    if (effectiveRetryable && item.attempt() < item.maxAttempts()) {
                        retried++;
                    } else {
                        dead++;
                    }
                }
            } finally {
                inFlight.remove(item.id());
            }
        }
        totalClaimed.addAndGet(items.size());
        totalSucceeded.addAndGet(succeeded);
        totalRetried.addAndGet(retried);
        totalDead.addAndGet(dead);
        totalTicks.incrementAndGet();
        return new TickResult(adapter.queueName(), recovered, items.size(), succeeded, retried, dead, clock.instant());
    }

    public Map<String, Long> metrics() {
        Map<String, Long> metrics = new LinkedHashMap<>(adapter.metrics(clock.instant()));
        metrics.put("runtime.ticks", totalTicks.get());
        metrics.put("runtime.claimed", totalClaimed.get());
        metrics.put("runtime.succeeded", totalSucceeded.get());
        metrics.put("runtime.retried", totalRetried.get());
        metrics.put("runtime.dead", totalDead.get());
        metrics.put("runtime.recovered", totalRecovered.get());
        return metrics;
    }

    private synchronized void ensureHeartbeat() {
        if (heartbeatExecutor != null) {
            return;
        }
        heartbeatExecutor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "automation-heartbeat-" + adapter.queueName());
            thread.setDaemon(true);
            return thread;
        });
        long intervalMillis = Math.max(50, properties.getHeartbeatInterval().toMillis());
        heartbeatExecutor.scheduleAtFixedRate(() -> {
            try {
                if (!inFlight.isEmpty()) {
                    adapter.heartbeat(workerId, List.copyOf(inFlight), properties.getLease(), clock.instant());
                }
            } catch (RuntimeException ignored) {
                // heartbeat failures are retried on the next interval; lease recovery covers a lost worker
            }
        }, intervalMillis, intervalMillis, TimeUnit.MILLISECONDS);
    }

    @PreDestroy
    public void close() {
        ScheduledExecutorService executor = heartbeatExecutor;
        if (executor != null) {
            executor.shutdownNow();
        }
    }
}
