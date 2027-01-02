package com.affiliateos.backend.ai.application;

import com.affiliateos.backend.ai.domain.AgentApproval;
import com.affiliateos.backend.ai.domain.AgentRun;
import com.affiliateos.backend.ai.domain.AgentTaskOutbox;
import com.affiliateos.backend.ai.infrastructure.AgentApprovalRepository;
import com.affiliateos.backend.ai.infrastructure.AgentRunRepository;
import com.affiliateos.backend.ai.infrastructure.AgentTaskOutboxRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * PB-3 DB backlog snapshot for AI gauges (refresh every 30s by default; interval
 * configurable via affiliateos.ai.metrics.refresh-interval-ms, initial delay via
 * affiliateos.ai.metrics.initial-delay-ms). A failed refresh keeps the previous
 * values and never throws out of the tick.
 */
public class AiMetricsCollector {

    private static final Logger log = LoggerFactory.getLogger(AiMetricsCollector.class);

    private final AgentTaskOutboxRepository outboxRepository;
    private final AgentRunRepository runRepository;
    private final AgentApprovalRepository approvalRepository;
    private final Clock clock;
    private final AiMetrics metrics;

    public AiMetricsCollector(
            AgentTaskOutboxRepository outboxRepository,
            AgentRunRepository runRepository,
            AgentApprovalRepository approvalRepository,
            Clock clock,
            AiMetrics metrics
    ) {
        this.outboxRepository = outboxRepository;
        this.runRepository = runRepository;
        this.approvalRepository = approvalRepository;
        this.clock = clock;
        this.metrics = metrics;
    }

    @Scheduled(
            fixedDelayString = "${affiliateos.ai.metrics.refresh-interval-ms:30000}",
            initialDelayString = "${affiliateos.ai.metrics.initial-delay-ms:15000}"
    )
    public void scheduledRefresh() {
        try {
            refresh();
        } catch (RuntimeException exception) {
            log.warn("AI metrics refresh failed: {}", exception.getClass().getSimpleName());
        }
    }

    /** Visible for tests: recompute the DB backlog gauges now. */
    public void refresh() {
        Instant now = clock.instant();
        long outboxPending = outboxRepository.countByStatus(AgentTaskOutbox.Status.PENDING);
        long outboxAge = ageSeconds(outboxRepository.findMinAvailableAtByStatus(AgentTaskOutbox.Status.PENDING), now);
        long runsRunning = runRepository.countByStatus(AgentRun.Status.RUNNING);
        long runsAge = ageSeconds(runRepository.findMinStartedAtByStatus(AgentRun.Status.RUNNING), now);
        long approvalsPending = approvalRepository.countByStatus(AgentApproval.Status.PENDING);
        long approvalsAge = ageSeconds(
                approvalRepository.findMinCreatedAtByStatus(AgentApproval.Status.PENDING), now);
        metrics.updateBacklog(outboxPending, outboxAge, runsRunning, runsAge, approvalsPending, approvalsAge);
    }

    private static long ageSeconds(Instant oldest, Instant now) {
        if (oldest == null) {
            return 0;
        }
        long seconds = Duration.between(oldest, now).toSeconds();
        return Math.max(0, seconds);
    }
}
