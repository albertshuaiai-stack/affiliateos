package com.affiliateos.backend.campaign.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable launch result (one per launch task). Rows are only inserted; the
 * schema and the application never mutate them.
 */
@Entity
@Table(name = "launch_task_results")
public class LaunchTaskResult {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "task_id", nullable = false, updatable = false)
    private UUID taskId;

    @Column(name = "external_account_id", length = 64, updatable = false)
    private String externalAccountId;

    @Column(name = "external_campaign_id", length = 64, updatable = false)
    private String externalCampaignId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "external_adgroup_ids", nullable = false, updatable = false)
    private List<Object> externalAdgroupIds = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "external_ad_ids", nullable = false, updatable = false)
    private List<Object> externalAdIds = new ArrayList<>();

    @Column(name = "final_url", length = 2048, updatable = false)
    private String finalUrl;

    @Column(name = "tracking_template", length = 2048, updatable = false)
    private String trackingTemplate;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "request_summary", updatable = false)
    private Map<String, Object> requestSummary;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "response_summary", updatable = false)
    private Map<String, Object> responseSummary;

    @Column(name = "http_status", updatable = false)
    private Integer httpStatus;

    @Column(name = "error_category", length = 30, updatable = false)
    private String errorCategory;

    @Column(name = "error_code", length = 60, updatable = false)
    private String errorCode;

    @Column(name = "raw_hash", length = 64, updatable = false)
    private String rawHash;

    @Column(name = "started_at", updatable = false)
    private Instant startedAt;

    @Column(name = "finished_at", updatable = false)
    private Instant finishedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected LaunchTaskResult() {
    }

    public static LaunchTaskResult create(
            UUID workspaceId,
            UUID taskId,
            String externalAccountId,
            String externalCampaignId,
            List<Object> externalAdgroupIds,
            List<Object> externalAdIds,
            String finalUrl,
            String trackingTemplate,
            Map<String, Object> requestSummary,
            Map<String, Object> responseSummary,
            Integer httpStatus,
            String errorCategory,
            String errorCode,
            String rawHash,
            Instant startedAt,
            Instant finishedAt
    ) {
        LaunchTaskResult result = new LaunchTaskResult();
        result.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        result.taskId = Objects.requireNonNull(taskId, "taskId cannot be null");
        result.externalAccountId = externalAccountId;
        result.externalCampaignId = externalCampaignId;
        result.externalAdgroupIds = externalAdgroupIds == null ? new ArrayList<>() : new ArrayList<>(externalAdgroupIds);
        result.externalAdIds = externalAdIds == null ? new ArrayList<>() : new ArrayList<>(externalAdIds);
        result.finalUrl = finalUrl;
        result.trackingTemplate = trackingTemplate;
        result.requestSummary = requestSummary == null ? null : new LinkedHashMap<>(requestSummary);
        result.responseSummary = responseSummary == null ? null : new LinkedHashMap<>(responseSummary);
        result.httpStatus = httpStatus;
        result.errorCategory = errorCategory;
        result.errorCode = errorCode;
        result.rawHash = rawHash;
        result.startedAt = startedAt;
        result.finishedAt = finishedAt;
        result.createdAt = Instant.now();
        return result;
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public UUID getTaskId() {
        return taskId;
    }

    public String getExternalAccountId() {
        return externalAccountId;
    }

    public String getExternalCampaignId() {
        return externalCampaignId;
    }

    public List<Object> getExternalAdgroupIds() {
        return externalAdgroupIds == null ? null : new ArrayList<>(externalAdgroupIds);
    }

    public List<Object> getExternalAdIds() {
        return externalAdIds == null ? null : new ArrayList<>(externalAdIds);
    }

    public String getFinalUrl() {
        return finalUrl;
    }

    public String getTrackingTemplate() {
        return trackingTemplate;
    }

    public Map<String, Object> getRequestSummary() {
        return requestSummary == null ? null : new LinkedHashMap<>(requestSummary);
    }

    public Map<String, Object> getResponseSummary() {
        return responseSummary == null ? null : new LinkedHashMap<>(responseSummary);
    }

    public Integer getHttpStatus() {
        return httpStatus;
    }

    public String getErrorCategory() {
        return errorCategory;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getRawHash() {
        return rawHash;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
