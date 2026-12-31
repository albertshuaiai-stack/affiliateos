package com.affiliateos.backend.analytics.domain;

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

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Anomaly finding (4.10 §3.3.5). Detected by deterministic rules after a
 * refresh. Only one non-terminal (OPEN/ACKNOWLEDGED) row exists per
 * workspace x rule_code x metric_code x metric_date x scope_key; repeated
 * evaluation updates that row in place (observed/baseline/deviation/severity),
 * and a finding that reappears after a terminal state creates a new row.
 * State machine: OPEN -> ACKNOWLEDGED -> RESOLVED | DISMISSED; OPEN ->
 * RESOLVED | DISMISSED. RESOLVED/DISMISSED are final (409 on any action).
 */
@Entity
@Table(name = "metric_anomalies")
public class MetricAnomaly {

    private static final int MAX_NOTE = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "rule_code", nullable = false, length = 40, updatable = false)
    private String ruleCode;

    @Column(name = "metric_code", nullable = false, length = 40, updatable = false)
    private String metricCode;

    @Column(name = "metric_date", nullable = false, updatable = false)
    private LocalDate metricDate;

    @Column(name = "scope_key", nullable = false, length = 200, updatable = false)
    private String scopeKey = "";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, Object> scope = new LinkedHashMap<>();

    @Column(name = "observed_value", nullable = false, precision = 18, scale = 6)
    private BigDecimal observedValue;

    @Column(name = "baseline_value", precision = 18, scale = 6)
    private BigDecimal baselineValue;

    @Column(name = "deviation_ratio", precision = 18, scale = 6)
    private BigDecimal deviationRatio;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private AnomalySeverity severity;

    @Column(length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AnomalyStatus status = AnomalyStatus.OPEN;

    @Column(name = "acknowledged_by")
    private UUID acknowledgedBy;

    @Column(name = "acknowledged_at")
    private Instant acknowledgedAt;

    @Column(name = "resolved_by")
    private UUID resolvedBy;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(length = 500)
    private String note;

    @Column(name = "detected_at", nullable = false)
    private Instant detectedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MetricAnomaly() {
    }

    public static MetricAnomaly create(
            UUID workspaceId,
            String ruleCode,
            String metricCode,
            LocalDate metricDate,
            String scopeKey,
            Map<String, Object> scope,
            BigDecimal observedValue,
            BigDecimal baselineValue,
            BigDecimal deviationRatio,
            AnomalySeverity severity,
            String currency,
            Instant now
    ) {
        Objects.requireNonNull(workspaceId, "workspaceId");
        Objects.requireNonNull(ruleCode, "ruleCode");
        Objects.requireNonNull(metricCode, "metricCode");
        Objects.requireNonNull(metricDate, "metricDate");
        Objects.requireNonNull(observedValue, "observedValue");
        Objects.requireNonNull(severity, "severity");
        Instant timestamp = Objects.requireNonNull(now, "now");
        MetricAnomaly anomaly = new MetricAnomaly();
        anomaly.workspaceId = workspaceId;
        anomaly.ruleCode = ruleCode;
        anomaly.metricCode = metricCode;
        anomaly.metricDate = metricDate;
        anomaly.scopeKey = scopeKey == null ? "" : scopeKey;
        anomaly.scope = scope == null ? new LinkedHashMap<>() : new LinkedHashMap<>(scope);
        anomaly.observedValue = observedValue;
        anomaly.baselineValue = baselineValue;
        anomaly.deviationRatio = deviationRatio;
        anomaly.severity = severity;
        anomaly.currency = currency;
        anomaly.status = AnomalyStatus.OPEN;
        anomaly.detectedAt = timestamp;
        anomaly.createdAt = timestamp;
        anomaly.updatedAt = timestamp;
        return anomaly;
    }

    /** Re-evaluation while the finding is still open/acknowledged. */
    public void updateObservation(
            BigDecimal observedValue,
            BigDecimal baselineValue,
            BigDecimal deviationRatio,
            AnomalySeverity severity,
            String currency,
            Map<String, Object> scope,
            Instant now
    ) {
        if (status.isTerminal()) {
            throw new IllegalStateException("A terminal anomaly cannot be updated");
        }
        this.observedValue = Objects.requireNonNull(observedValue, "observedValue");
        this.baselineValue = baselineValue;
        this.deviationRatio = deviationRatio;
        this.severity = Objects.requireNonNull(severity, "severity");
        this.currency = currency;
        if (scope != null) {
            this.scope = new LinkedHashMap<>(scope);
        }
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    public void acknowledge(UUID actorUserId, String note, Instant now) {
        transition(AnomalyStatus.ACKNOWLEDGED, now);
        this.acknowledgedBy = Objects.requireNonNull(actorUserId, "actorUserId");
        this.acknowledgedAt = now;
        applyNote(note);
        this.updatedAt = now;
    }

    public void resolve(UUID actorUserId, String note, Instant now) {
        transition(AnomalyStatus.RESOLVED, now);
        this.resolvedBy = Objects.requireNonNull(actorUserId, "actorUserId");
        this.resolvedAt = now;
        applyNote(note);
        this.updatedAt = now;
    }

    public void dismiss(UUID actorUserId, String note, Instant now) {
        transition(AnomalyStatus.DISMISSED, now);
        this.resolvedBy = Objects.requireNonNull(actorUserId, "actorUserId");
        this.resolvedAt = now;
        applyNote(note);
        this.updatedAt = now;
    }

    private void applyNote(String note) {
        if (note != null) {
            if (note.length() > MAX_NOTE) {
                throw new IllegalArgumentException("note must not exceed 500 characters");
            }
            this.note = note;
        }
    }

    private void transition(AnomalyStatus next, Instant now) {
        if (!status.allowedNext().contains(next)) {
            throw new IllegalStateException("Invalid anomaly transition " + status + " -> " + next);
        }
        Objects.requireNonNull(now, "now");
        this.status = next;
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public String getRuleCode() {
        return ruleCode;
    }

    public String getMetricCode() {
        return metricCode;
    }

    public LocalDate getMetricDate() {
        return metricDate;
    }

    public String getScopeKey() {
        return scopeKey;
    }

    public Map<String, Object> getScope() {
        return scope == null ? Map.of() : Map.copyOf(scope);
    }

    public BigDecimal getObservedValue() {
        return observedValue;
    }

    public BigDecimal getBaselineValue() {
        return baselineValue;
    }

    public BigDecimal getDeviationRatio() {
        return deviationRatio;
    }

    public AnomalySeverity getSeverity() {
        return severity;
    }

    public String getCurrency() {
        return currency;
    }

    public AnomalyStatus getStatus() {
        return status;
    }

    public UUID getAcknowledgedBy() {
        return acknowledgedBy;
    }

    public Instant getAcknowledgedAt() {
        return acknowledgedAt;
    }

    public UUID getResolvedBy() {
        return resolvedBy;
    }

    public Instant getResolvedAt() {
        return resolvedAt;
    }

    public String getNote() {
        return note;
    }

    public Instant getDetectedAt() {
        return detectedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
