package com.affiliateos.backend.ai.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.UUID;

/**
 * 4.8.3 dispatch worker settings. Disabled by default so the control plane can
 * run without an Agent runtime; turn on with affiliateos.ai.worker.enabled=true
 * together with affiliateos.ai.runtime.enabled=true (HTTP runtime client).
 */
@ConfigurationProperties(prefix = "affiliateos.ai.worker")
public class AiWorkerProperties {

    private boolean enabled = false;
    private int batchSize = 5;
    /**
     * Outbox lease. P1-1: the lease MUST cover the runtime HTTP read timeout
     * plus a safety margin (default 180s vs 120s read timeout; enforced when
     * the worker is enabled) because a claimed event is finalized only after
     * the synchronous start/pause/resume/cancel call returns.
     */
    private Duration lease = Duration.ofSeconds(180);
    /** Task-level dispatch attempts before the task fails (design Q7 default 3). */
    private int maxAttempts = 3;
    private Duration backoffBase = Duration.ofSeconds(10);
    private Duration backoffCap = Duration.ofSeconds(300);
    private int timeoutBatchSize = 20;
    private int approvalBatchSize = 20;
    /**
     * Unique per worker instance (P2-4): two instances must never share a
     * workerId, otherwise lease ownership checks cannot tell them apart.
     */
    private String workerId = "ai-worker-" + UUID.randomUUID();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getBatchSize() {
        return batchSize;
    }

    public void setBatchSize(int batchSize) {
        this.batchSize = batchSize;
    }

    public Duration getLease() {
        return lease;
    }

    public void setLease(Duration lease) {
        this.lease = lease;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public void setMaxAttempts(int maxAttempts) {
        this.maxAttempts = maxAttempts;
    }

    public Duration getBackoffBase() {
        return backoffBase;
    }

    public void setBackoffBase(Duration backoffBase) {
        this.backoffBase = backoffBase;
    }

    public Duration getBackoffCap() {
        return backoffCap;
    }

    public void setBackoffCap(Duration backoffCap) {
        this.backoffCap = backoffCap;
    }

    public int getTimeoutBatchSize() {
        return timeoutBatchSize;
    }

    public void setTimeoutBatchSize(int timeoutBatchSize) {
        this.timeoutBatchSize = timeoutBatchSize;
    }

    public int getApprovalBatchSize() {
        return approvalBatchSize;
    }

    public void setApprovalBatchSize(int approvalBatchSize) {
        this.approvalBatchSize = approvalBatchSize;
    }

    public String getWorkerId() {
        return workerId;
    }

    public void setWorkerId(String workerId) {
        this.workerId = workerId;
    }
}
