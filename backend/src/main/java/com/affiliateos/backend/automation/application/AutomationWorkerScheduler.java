package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.application.runtime.WorkerRuntime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.Objects;

/**
 * Periodically materializes due schedules and ticks the task and outbox
 * workers. Each step is isolated so one failing loop does not stop the others.
 */
public class AutomationWorkerScheduler {

    private static final Logger log = LoggerFactory.getLogger(AutomationWorkerScheduler.class);

    private final ScheduledJobMaterializer materializer;
    private final WorkerRuntime taskWorkerRuntime;
    private final WorkerRuntime outboxWorkerRuntime;

    public AutomationWorkerScheduler(
            ScheduledJobMaterializer materializer,
            WorkerRuntime taskWorkerRuntime,
            WorkerRuntime outboxWorkerRuntime
    ) {
        this.materializer = Objects.requireNonNull(materializer, "materializer cannot be null");
        this.taskWorkerRuntime = Objects.requireNonNull(taskWorkerRuntime, "taskWorkerRuntime cannot be null");
        this.outboxWorkerRuntime = Objects.requireNonNull(outboxWorkerRuntime, "outboxWorkerRuntime cannot be null");
    }

    /**
     * Each loop runs on its own scheduler thread so a slow handler in one queue
     * never blocks the materializer or the other queue (4.9 audit P2-2).
     */
    @Scheduled(fixedDelayString = "${affiliateos.automation.worker.tick-interval-ms:3000}")
    public void materialize() {
        try {
            ScheduledJobMaterializer.MaterializeResult result = materializer.materializeOnce();
            if (result.runsCreated() > 0 || result.runsSkipped() > 0) {
                log.info("Automation materializer: jobsDue={} runsCreated={} runsSkipped={}",
                        result.jobsDue(), result.runsCreated(), result.runsSkipped());
            }
        } catch (RuntimeException exception) {
            log.warn("Automation materializer tick failed: {}", exception.getClass().getSimpleName());
        }
    }

    @Scheduled(fixedDelayString = "${affiliateos.automation.worker.tick-interval-ms:3000}")
    public void tickTasks() {
        try {
            WorkerRuntime.TickResult result = taskWorkerRuntime.tick();
            if (result.claimed() > 0 || result.recovered() > 0) {
                log.info("Automation task worker: claimed={} succeeded={} retried={} dead={} recovered={}",
                        result.claimed(), result.succeeded(), result.retried(), result.dead(), result.recovered());
            }
        } catch (RuntimeException exception) {
            log.warn("Automation task worker tick failed: {}", exception.getClass().getSimpleName());
        }
    }

    @Scheduled(fixedDelayString = "${affiliateos.automation.worker.tick-interval-ms:3000}")
    public void tickOutbox() {
        try {
            WorkerRuntime.TickResult result = outboxWorkerRuntime.tick();
            if (result.claimed() > 0 || result.recovered() > 0) {
                log.info("Automation outbox worker: claimed={} succeeded={} retried={} dead={} recovered={}",
                        result.claimed(), result.succeeded(), result.retried(), result.dead(), result.recovered());
            }
        } catch (RuntimeException exception) {
            log.warn("Automation outbox worker tick failed: {}", exception.getClass().getSimpleName());
        }
    }
}
