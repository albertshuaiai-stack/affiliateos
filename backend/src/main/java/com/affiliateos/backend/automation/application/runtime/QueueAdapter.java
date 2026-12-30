package com.affiliateos.backend.automation.application.runtime;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Queue adapter SPI: each owning table keeps its own state machine; the
 * runtime only claims, heartbeats, completes or retries work through this
 * contract (4.9 §6.8).
 */
public interface QueueAdapter {

    String queueName();

    List<WorkItem> claimBatch(String workerId, int limit, Duration lease, Instant now);

    void heartbeat(String workerId, Collection<UUID> workIds, Duration lease, Instant now);

    void markSucceeded(UUID workId, Map<String, Object> outputSummary, Instant now);

    void markRetryOrDead(UUID workId, String errorCode, String errorSummary, boolean retryable, Instant now);

    int recoverExpired(String workerId, Instant now);

    Map<String, Long> metrics(Instant now);
}
