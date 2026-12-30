package com.affiliateos.backend.integration.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Generic sync run record (integration connections now; 4.3.5 affiliate
 * account syncs reuse this table in a later phase).
 *
 * <p>State machine: QUEUED -&gt; RUNNING -&gt; SUCCEEDED | PARTIAL | FAILED |
 * CANCELLED; QUEUED -&gt; CANCELLED. Terminal states are final; a retry is a
 * new run. Only the sync executor moves a run.</p>
 */
@Entity
@Table(name = "integration_sync_runs")
public class IntegrationSyncRun {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "provider_id", nullable = false, updatable = false)
    private UUID providerId;

    @Column(name = "connection_id", updatable = false)
    private UUID connectionId;

    @Column(name = "network_account_id", updatable = false)
    private UUID networkAccountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_module", nullable = false, length = 20)
    private SyncRunSourceModule sourceModule = SyncRunSourceModule.INTEGRATION;

    @Enumerated(EnumType.STRING)
    @Column(name = "trigger", nullable = false, length = 20)
    private SyncRunTrigger trigger = SyncRunTrigger.MANUAL;

    @Column(name = "workflow_run_id")
    private UUID workflowRunId;

    @Column(name = "idempotency_key", length = 200)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SyncRunStatus status = SyncRunStatus.QUEUED;

    @Column(name = "window_start")
    private Instant windowStart;

    @Column(name = "window_end")
    private Instant windowEnd;

    @Column(name = "cursor_before")
    private String cursorBefore;

    @Column(name = "cursor_after")
    private String cursorAfter;

    @Column(name = "items_fetched", nullable = false)
    private int itemsFetched;

    @Column(name = "items_created", nullable = false)
    private int itemsCreated;

    @Column(name = "items_updated", nullable = false)
    private int itemsUpdated;

    @Column(name = "items_skipped", nullable = false)
    private int itemsSkipped;

    @Column(name = "items_failed", nullable = false)
    private int itemsFailed;

    @Column(nullable = false)
    private int attempt = 1;

    @Column(name = "error_code", length = 60)
    private String errorCode;

    @Column(name = "error_summary", length = 500)
    private String errorSummary;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected IntegrationSyncRun() {
    }

    private IntegrationSyncRun(
            UUID workspaceId,
            UUID providerId,
            UUID connectionId,
            SyncRunSourceModule sourceModule,
            SyncRunTrigger trigger,
            Instant windowStart,
            Instant windowEnd,
            UUID createdBy
    ) {
        this.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId");
        this.providerId = Objects.requireNonNull(providerId, "providerId");
        this.connectionId = connectionId;
        this.sourceModule = Objects.requireNonNull(sourceModule, "sourceModule");
        this.trigger = Objects.requireNonNull(trigger, "trigger");
        this.windowStart = windowStart;
        this.windowEnd = windowEnd;
        this.status = SyncRunStatus.QUEUED;
        this.createdBy = createdBy;
    }

    public static IntegrationSyncRun queued(
            UUID workspaceId,
            UUID providerId,
            UUID connectionId,
            SyncRunTrigger trigger,
            Instant windowStart,
            Instant windowEnd,
            UUID createdBy
    ) {
        if (connectionId == null) {
            throw new IllegalArgumentException("connectionId is required for integration sync runs");
        }
        return new IntegrationSyncRun(
                workspaceId,
                providerId,
                connectionId,
                SyncRunSourceModule.INTEGRATION,
                trigger,
                windowStart,
                windowEnd,
                createdBy
        );
    }

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }

    public void markRunning(Instant now) {
        if (status != SyncRunStatus.QUEUED) {
            throw new IllegalStateException("Only QUEUED sync runs can start; current=" + status);
        }
        this.status = SyncRunStatus.RUNNING;
        this.startedAt = now;
    }

    public void finish(
            SyncRunStatus finalStatus,
            int fetched,
            int created,
            int updated,
            int skipped,
            int failed,
            String cursorAfter,
            String errorCode,
            String errorSummary,
            Instant now
    ) {
        if (status != SyncRunStatus.RUNNING) {
            throw new IllegalStateException("Only RUNNING sync runs can finish; current=" + status);
        }
        if (finalStatus != SyncRunStatus.SUCCEEDED
                && finalStatus != SyncRunStatus.PARTIAL
                && finalStatus != SyncRunStatus.FAILED) {
            throw new IllegalArgumentException("Invalid final sync run status: " + finalStatus);
        }
        this.status = finalStatus;
        this.itemsFetched = Math.max(0, fetched);
        this.itemsCreated = Math.max(0, created);
        this.itemsUpdated = Math.max(0, updated);
        this.itemsSkipped = Math.max(0, skipped);
        this.itemsFailed = Math.max(0, failed);
        this.cursorAfter = cursorAfter;
        this.errorCode = errorCode;
        this.errorSummary = errorSummary;
        this.finishedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public UUID getProviderId() {
        return providerId;
    }

    public UUID getConnectionId() {
        return connectionId;
    }

    public UUID getNetworkAccountId() {
        return networkAccountId;
    }

    public SyncRunSourceModule getSourceModule() {
        return sourceModule;
    }

    public SyncRunTrigger getTrigger() {
        return trigger;
    }

    public UUID getWorkflowRunId() {
        return workflowRunId;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public SyncRunStatus getStatus() {
        return status;
    }

    public Instant getWindowStart() {
        return windowStart;
    }

    public Instant getWindowEnd() {
        return windowEnd;
    }

    public String getCursorBefore() {
        return cursorBefore;
    }

    public String getCursorAfter() {
        return cursorAfter;
    }

    public int getItemsFetched() {
        return itemsFetched;
    }

    public int getItemsCreated() {
        return itemsCreated;
    }

    public int getItemsUpdated() {
        return itemsUpdated;
    }

    public int getItemsSkipped() {
        return itemsSkipped;
    }

    public int getItemsFailed() {
        return itemsFailed;
    }

    public int getAttempt() {
        return attempt;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getErrorSummary() {
        return errorSummary;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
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
}
