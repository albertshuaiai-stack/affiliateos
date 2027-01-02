package com.affiliateos.backend.ai.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * PB-3 retention scheduler (daily by default, low-peak; initial delay 5 min).
 * No-op unless affiliateos.ai.retention.enabled=true. The service itself
 * enforces dry-run default, batching, advisory lock and audits.
 */
public class AiRetentionScheduler {

    private static final Logger log = LoggerFactory.getLogger(AiRetentionScheduler.class);

    private final AiRetentionProperties properties;
    private final AiRetentionService retentionService;

    public AiRetentionScheduler(AiRetentionProperties properties, AiRetentionService retentionService) {
        this.properties = properties;
        this.retentionService = retentionService;
    }

    @Scheduled(
            fixedDelayString = "${affiliateos.ai.retention.interval-ms:86400000}",
            initialDelayString = "${affiliateos.ai.retention.initial-delay-ms:300000}"
    )
    public void scheduledTick() {
        if (!properties.isEnabled()) {
            return;
        }
        try {
            AiRetentionService.Result result = retentionService.cleanup();
            if (result.skipped()) {
                log.info("AI retention scheduler: skipped (mutex)");
            }
        } catch (RuntimeException exception) {
            log.warn("AI retention scheduler tick failed: {}", exception.getClass().getSimpleName());
        }
    }
}
