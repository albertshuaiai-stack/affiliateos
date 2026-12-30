package com.affiliateos.backend.tracking.domain;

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

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Completeness per account × report_date (4.6 §15.5). PROVISIONAL before the
 * cutoff; after the cutoff COMPLETE only when coverage is 100%, otherwise
 * PARTIAL; no expected rows -> UNKNOWN. Receiving one row never makes a day
 * COMPLETE.
 */
@Entity
@Table(name = "metric_day_state")
public class MetricDayState {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "traffic_source", nullable = false, length = 40)
    private String trafficSource;

    @Column(name = "traffic_source_account_id", nullable = false, updatable = false)
    private UUID trafficSourceAccountId;

    @Column(name = "report_date", nullable = false, updatable = false)
    private LocalDate reportDate;

    @Column(name = "expected_rows")
    private Integer expectedRows;

    @Column(name = "received_rows")
    private Integer receivedRows;

    @Column(name = "missing_rows")
    private Integer missingRows;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "missing_keys", columnDefinition = "jsonb")
    private List<Map<String, Object>> missingKeys;

    @Column(name = "coverage_ratio")
    private BigDecimal coverageRatio;

    @Column(name = "cutoff_at", nullable = false)
    private Instant cutoffAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false, length = 20)
    private CompletenessState state = CompletenessState.UNKNOWN;

    @Column(name = "computed_at")
    private Instant computedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "quality_flag", nullable = false, length = 10)
    private QualityFlag qualityFlag = QualityFlag.OK;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MetricDayState() {
    }

    public static MetricDayState create(
            UUID workspaceId,
            String trafficSource,
            UUID trafficSourceAccountId,
            LocalDate reportDate,
            Instant cutoffAt,
            Instant now
    ) {
        MetricDayState state = new MetricDayState();
        state.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        if (trafficSource == null || trafficSource.isBlank()) {
            throw new IllegalArgumentException("trafficSource is required");
        }
        state.trafficSource = trafficSource.trim();
        state.trafficSourceAccountId = Objects.requireNonNull(trafficSourceAccountId,
                "trafficSourceAccountId cannot be null");
        state.reportDate = Objects.requireNonNull(reportDate, "reportDate cannot be null");
        state.cutoffAt = Objects.requireNonNull(cutoffAt, "cutoffAt cannot be null");
        state.state = CompletenessState.UNKNOWN;
        state.qualityFlag = QualityFlag.OK;
        state.updatedAt = now == null ? Instant.now() : now;
        return state;
    }

    /**
     * Recomputes the day state from expected/received rows. Coverage is NULL when
     * expected is 0. State is decided by cutoff + coverage only (never by a single
     * received row).
     */
    public void recompute(
            int expectedRows,
            int receivedRows,
            List<Map<String, Object>> missingKeys,
            Instant cutoffAt,
            Instant now
    ) {
        if (expectedRows < 0 || receivedRows < 0) {
            throw new IllegalArgumentException("row counts must not be negative");
        }
        this.expectedRows = expectedRows;
        this.receivedRows = receivedRows;
        int missing = Math.max(0, expectedRows - Math.min(expectedRows, receivedRows));
        this.missingRows = expectedRows == 0 ? 0 : missing;
        this.missingKeys = expectedRows == 0 || missingKeys == null || missingKeys.isEmpty() ? null : copyKeys(missingKeys);
        this.coverageRatio = expectedRows == 0
                ? null
                : BigDecimal.valueOf(Math.min(expectedRows, receivedRows))
                        .divide(BigDecimal.valueOf(expectedRows), 6, java.math.RoundingMode.HALF_UP);
        Instant cutoff = cutoffAt == null ? this.cutoffAt : cutoffAt;
        this.cutoffAt = cutoff;
        Instant at = now == null ? Instant.now() : now;
        if (expectedRows == 0) {
            // expected=0 means nothing is expected: UNKNOWN, even if rows were received (never PARTIAL).
            this.state = CompletenessState.UNKNOWN;
        } else if (at.isBefore(cutoff)) {
            this.state = CompletenessState.PROVISIONAL;
        } else if (receivedRows >= expectedRows) {
            this.state = CompletenessState.COMPLETE;
        } else {
            this.state = CompletenessState.PARTIAL;
        }
        this.computedAt = at;
        this.updatedAt = at;
    }

    public void setQualityFlag(QualityFlag flag) {
        this.qualityFlag = Objects.requireNonNull(flag, "qualityFlag cannot be null");
    }

    private static List<Map<String, Object>> copyKeys(List<Map<String, Object>> keys) {
        List<Map<String, Object>> copy = new ArrayList<>();
        for (Map<String, Object> key : keys) {
            copy.add(key == null ? null : new LinkedHashMap<>(key));
        }
        return copy;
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

    public String getTrafficSource() {
        return trafficSource;
    }

    public UUID getTrafficSourceAccountId() {
        return trafficSourceAccountId;
    }

    public LocalDate getReportDate() {
        return reportDate;
    }

    public Integer getExpectedRows() {
        return expectedRows;
    }

    public Integer getReceivedRows() {
        return receivedRows;
    }

    public Integer getMissingRows() {
        return missingRows;
    }

    public List<Map<String, Object>> getMissingKeys() {
        return missingKeys == null ? null : copyKeys(missingKeys);
    }

    public BigDecimal getCoverageRatio() {
        return coverageRatio;
    }

    public Instant getCutoffAt() {
        return cutoffAt;
    }

    public CompletenessState getState() {
        return state;
    }

    public Instant getComputedAt() {
        return computedAt;
    }

    public QualityFlag getQualityFlag() {
        return qualityFlag;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
