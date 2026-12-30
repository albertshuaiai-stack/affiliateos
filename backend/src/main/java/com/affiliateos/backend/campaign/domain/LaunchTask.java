package com.affiliateos.backend.campaign.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "launch_tasks")
public class LaunchTask {

    public static final int MAX_ATTEMPTS = 3;
    private static final int MAX_ERROR_CODE = 60;
    private static final int MAX_ERROR_SUMMARY = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "campaign_id", nullable = false, updatable = false)
    private UUID campaignId;

    @Column(name = "ad_group_id")
    private UUID adGroupId;

    @Column(name = "ad_id")
    private UUID adId;

    @Column(name = "traffic_source", nullable = false, length = 40)
    private String trafficSource;

    @Column(name = "traffic_source_account_id")
    private UUID trafficSourceAccountId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private LaunchTaskAction action;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, Object> payload = new LinkedHashMap<>();

    @Column(name = "payload_digest", nullable = false, length = 64)
    private String payloadDigest;

    @Column(name = "decision_id")
    private UUID decisionId;

    @Column(name = "approval_id")
    private UUID approvalId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private LaunchTaskStatus status = LaunchTaskStatus.QUEUED;

    @Column(nullable = false)
    private int attempt;

    @Column(name = "lease_until")
    private Instant leaseUntil;

    @Column(name = "claim_token", length = 80)
    private String claimToken;

    @Column(name = "error_category", length = 30)
    private String errorCategory;

    @Column(name = "error_code", length = 60)
    private String errorCode;

    @Column(name = "error_summary", length = 500)
    private String errorSummary;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    protected LaunchTask() {
    }

    public static LaunchTask create(
            UUID workspaceId,
            UUID campaignId,
            UUID adGroupId,
            UUID adId,
            String trafficSource,
            UUID trafficSourceAccountId,
            LaunchTaskAction action,
            Map<String, Object> payload,
            String payloadDigest,
            UUID createdBy
    ) {
        LaunchTask task = new LaunchTask();
        task.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        task.campaignId = Objects.requireNonNull(campaignId, "campaignId cannot be null");
        task.adGroupId = adGroupId;
        task.adId = adId;
        task.trafficSource = Objects.requireNonNull(trafficSource, "trafficSource cannot be null");
        task.trafficSourceAccountId = trafficSourceAccountId;
        task.action = Objects.requireNonNull(action, "action cannot be null");
        task.payload = payload == null ? new LinkedHashMap<>() : new LinkedHashMap<>(payload);
        if (payloadDigest == null || !payloadDigest.matches("^[0-9a-f]{64}$")) {
            throw new IllegalArgumentException("payloadDigest must be a SHA-256 hex digest");
        }
        task.payloadDigest = payloadDigest;
        task.status = LaunchTaskStatus.QUEUED;
        task.attempt = 0;
        task.createdBy = createdBy;
        Instant now = Instant.now();
        task.createdAt = now;
        task.updatedAt = now;
        return task;
    }

    /**
     * Claims the task for an ads_front worker. A task can be claimed when QUEUED or
     * when a previous claim's lease expired; each claim increments attempt and
     * rotates the claim token (the single lease token required on the callback).
     */
    public void claim(String newClaimToken, Instant leaseUntil, Instant now) {
        boolean leaseExpired = (status == LaunchTaskStatus.CLAIMED || status == LaunchTaskStatus.EXECUTING)
                && this.leaseUntil != null && this.leaseUntil.isBefore(now);
        boolean claimable = status == LaunchTaskStatus.QUEUED
                || (leaseExpired && attempt < MAX_ATTEMPTS);
        if (!claimable) {
            throw new IllegalStateException("Launch task cannot be claimed in status " + status);
        }
        if (newClaimToken == null || newClaimToken.isBlank() || newClaimToken.length() > 80) {
            throw new IllegalArgumentException("claimToken is invalid");
        }
        this.status = LaunchTaskStatus.CLAIMED;
        this.claimToken = newClaimToken;
        this.leaseUntil = Objects.requireNonNull(leaseUntil, "leaseUntil cannot be null");
        this.attempt = attempt + 1;
        if (this.startedAt == null) {
            this.startedAt = now;
        }
    }

    public void markExecuting(String token) {
        requireClaimToken(token);
        if (status != LaunchTaskStatus.CLAIMED) {
            throw new IllegalStateException("Launch task cannot start executing in status " + status);
        }
        this.status = LaunchTaskStatus.EXECUTING;
    }

    /**
     * Lease expired after MAX_ATTEMPTS claims: the task is spent and must become
     * DEAD instead of being claimed again (P1-1; no attempt 4).
     */
    public void markDeadOnLeaseExpired(String categoryCode, String code, String summary, Instant now) {
        if (status != LaunchTaskStatus.CLAIMED && status != LaunchTaskStatus.EXECUTING) {
            throw new IllegalStateException("Launch task cannot expire in status " + status);
        }
        this.errorCategory = truncate(categoryCode, 30);
        this.errorCode = truncate(code, MAX_ERROR_CODE);
        this.errorSummary = truncate(summary, MAX_ERROR_SUMMARY);
        this.claimToken = null;
        this.leaseUntil = null;
        this.status = LaunchTaskStatus.DEAD;
        this.finishedAt = now;
    }

    public void markSucceeded(String claimToken, Instant now) {
        requireClaimToken(claimToken);
        if (status != LaunchTaskStatus.CLAIMED && status != LaunchTaskStatus.EXECUTING) {
            throw new IllegalStateException("Launch task cannot succeed in status " + status);
        }
        this.status = LaunchTaskStatus.SUCCEEDED;
        this.claimToken = null;
        this.leaseUntil = null;
        this.finishedAt = now;
        this.errorCategory = null;
        this.errorCode = null;
        this.errorSummary = null;
    }

    /**
     * Records a failed callback. Retryable categories (per 4.9 §6.7) go back to
     * QUEUED while attempt < MAX_ATTEMPTS; exhausted attempts become DEAD and
     * non-retryable failures become FAILED.
     */
    public void markFailure(
            String claimToken,
            String categoryCode,
            String code,
            String summary,
            boolean retryable,
            Instant now
    ) {
        requireClaimToken(claimToken);
        if (status != LaunchTaskStatus.CLAIMED && status != LaunchTaskStatus.EXECUTING) {
            throw new IllegalStateException("Launch task cannot fail in status " + status);
        }
        this.errorCategory = truncate(categoryCode, 30);
        this.errorCode = truncate(code, MAX_ERROR_CODE);
        this.errorSummary = truncate(summary, MAX_ERROR_SUMMARY);
        this.claimToken = null;
        this.leaseUntil = null;
        if (retryable && attempt < MAX_ATTEMPTS) {
            this.status = LaunchTaskStatus.QUEUED;
            return;
        }
        this.status = retryable ? LaunchTaskStatus.DEAD : LaunchTaskStatus.FAILED;
        this.finishedAt = now;
    }

    public void cancel(Instant now) {
        if (status != LaunchTaskStatus.QUEUED && status != LaunchTaskStatus.CLAIMED) {
            throw new IllegalStateException("Launch task cannot be cancelled in status " + status);
        }
        this.status = LaunchTaskStatus.CANCELLED;
        this.claimToken = null;
        this.leaseUntil = null;
        this.finishedAt = now;
    }

    public boolean isTerminal() {
        return status == LaunchTaskStatus.SUCCEEDED || status == LaunchTaskStatus.FAILED
                || status == LaunchTaskStatus.DEAD || status == LaunchTaskStatus.CANCELLED;
    }

    public boolean isLeaseExpired(Instant now) {
        return (status == LaunchTaskStatus.CLAIMED || status == LaunchTaskStatus.EXECUTING)
                && leaseUntil != null && leaseUntil.isBefore(now);
    }

    public void requireClaimToken(String token) {
        if (claimToken == null || !claimToken.equals(token)) {
            throw new IllegalStateException("Launch task claim token mismatch");
        }
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public UUID getCampaignId() {
        return campaignId;
    }

    public UUID getAdGroupId() {
        return adGroupId;
    }

    public UUID getAdId() {
        return adId;
    }

    public String getTrafficSource() {
        return trafficSource;
    }

    public UUID getTrafficSourceAccountId() {
        return trafficSourceAccountId;
    }

    public LaunchTaskAction getAction() {
        return action;
    }

    public Map<String, Object> getPayload() {
        return payload == null ? null : new LinkedHashMap<>(payload);
    }

    public String getPayloadDigest() {
        return payloadDigest;
    }

    public UUID getDecisionId() {
        return decisionId;
    }

    public UUID getApprovalId() {
        return approvalId;
    }

    public LaunchTaskStatus getStatus() {
        return status;
    }

    public int getAttempt() {
        return attempt;
    }

    public Instant getLeaseUntil() {
        return leaseUntil;
    }

    public String getClaimToken() {
        return claimToken;
    }

    public String getErrorCategory() {
        return errorCategory;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getErrorSummary() {
        return errorSummary;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }
}
