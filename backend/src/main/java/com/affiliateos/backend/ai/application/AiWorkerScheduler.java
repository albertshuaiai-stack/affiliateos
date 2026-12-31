package com.affiliateos.backend.ai.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

/** 4.8.3 scheduled tick: outbox events -> approval expiry -> stale-run timeouts. */
public class AiWorkerScheduler {

    private static final Logger log = LoggerFactory.getLogger(AiWorkerScheduler.class);

    private final AiWorkerService workerService;

    public AiWorkerScheduler(AiWorkerService workerService) {
        this.workerService = workerService;
    }

    @Scheduled(fixedDelayString = "${affiliateos.ai.worker.tick-interval-ms:3000}")
    public void tick() {
        try {
            AiWorkerService.TickResult result = workerService.tick();
            if (result.eventsProcessed() > 0 || result.approvalsExpired() > 0 || result.runsTimedOut() > 0
                    || result.staleClaimsRecovered() > 0) {
                log.info("AI worker: events={} approvalsExpired={} runsTimedOut={} staleClaimsRecovered={}",
                        result.eventsProcessed(), result.approvalsExpired(), result.runsTimedOut(),
                        result.staleClaimsRecovered());
            }
        } catch (RuntimeException exception) {
            log.warn("AI worker tick failed: {}", exception.getClass().getSimpleName());
        }
    }
}
