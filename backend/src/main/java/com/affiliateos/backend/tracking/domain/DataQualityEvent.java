package com.affiliateos.backend.tracking.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Append-only data quality event (freshness / completeness / quality lines are
 * not mixed in one code namespace; codes are defined in 4.6 §15.5). Dedupe key is
 * unique per workspace; a nullable dedupe key is allowed (no dedupe).
 */
@Entity
@Table(name = "data_quality_events")
public class DataQualityEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "traffic_source", nullable = false, length = 40)
    private String trafficSource;

    @Column(name = "traffic_source_account_id")
    private UUID trafficSourceAccountId;

    @Column(name = "report_date")
    private LocalDate reportDate;

    @Column(name = "entity_type", length = 40)
    private String entityType;

    @Column(name = "entity_id")
    private UUID entityId;

    @Column(name = "code", nullable = false, length = 60)
    private String code;

    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false, length = 10)
    private QualitySeverity severity;

    @Column(name = "message", length = 500)
    private String message;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "details", columnDefinition = "jsonb")
    private Map<String, Object> details;

    @Column(name = "detected_at", nullable = false)
    private Instant detectedAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "resolved_by")
    private UUID resolvedBy;

    @Column(name = "dedupe_key", length = 255)
    private String dedupeKey;

    protected DataQualityEvent() {
    }

    public static DataQualityEvent create(
            UUID workspaceId,
            String trafficSource,
            UUID trafficSourceAccountId,
            LocalDate reportDate,
            String entityType,
            UUID entityId,
            String code,
            QualitySeverity severity,
            String message,
            Map<String, Object> details,
            String dedupeKey,
            Instant detectedAt
    ) {
        DataQualityEvent event = new DataQualityEvent();
        event.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        if (trafficSource == null || trafficSource.isBlank()) {
            throw new IllegalArgumentException("trafficSource is required");
        }
        event.trafficSource = trafficSource.trim();
        event.trafficSourceAccountId = trafficSourceAccountId;
        event.reportDate = reportDate;
        event.entityType = entityType == null || entityType.isBlank() ? null
                : (entityType.length() > 40 ? entityType.substring(0, 40) : entityType.trim());
        event.entityId = entityId;
        if (code == null || code.isBlank() || code.trim().length() > 60) {
            throw new IllegalArgumentException("code is required (max 60 characters)");
        }
        event.code = code.trim();
        event.severity = Objects.requireNonNull(severity, "severity cannot be null");
        event.message = message == null || message.isBlank() ? null
                : (message.length() > 500 ? message.substring(0, 500) : message.trim());
        event.details = details == null ? null : new LinkedHashMap<>(details);
        event.dedupeKey = dedupeKey == null || dedupeKey.isBlank() ? null
                : (dedupeKey.length() > 255 ? dedupeKey.substring(0, 255) : dedupeKey.trim());
        event.detectedAt = detectedAt == null ? Instant.now() : detectedAt;
        return event;
    }

    public void resolve(UUID userId, Instant now) {
        if (resolvedAt != null) {
            return;
        }
        this.resolvedAt = now == null ? Instant.now() : now;
        this.resolvedBy = userId;
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public String getTrafficSource() {
        return trafficSource;
    }

    public UUID getTrafficSourceAccountId() {
        return trafficSourceAccountId;
    }

    public LocalDate getReportDate() {
        return reportDate;
    }

    public String getEntityType() {
        return entityType;
    }

    public UUID getEntityId() {
        return entityId;
    }

    public String getCode() {
        return code;
    }

    public QualitySeverity getSeverity() {
        return severity;
    }

    public String getMessage() {
        return message;
    }

    public Map<String, Object> getDetails() {
        return details == null ? null : new LinkedHashMap<>(details);
    }

    public Instant getDetectedAt() {
        return detectedAt;
    }

    public Instant getResolvedAt() {
        return resolvedAt;
    }

    public UUID getResolvedBy() {
        return resolvedBy;
    }

    public String getDedupeKey() {
        return dedupeKey;
    }
}
