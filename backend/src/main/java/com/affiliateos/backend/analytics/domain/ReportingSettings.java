package com.affiliateos.backend.analytics.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.ZoneId;
import java.time.DateTimeException;
import java.util.Objects;
import java.util.UUID;

/**
 * Workspace reporting settings (4.10 §3.3.7). One row per workspace, created
 * lazily; no row = defaults (UTC, week start Monday). display_timezone only
 * affects "today/this week" boundaries, export file names and presentation -
 * it never re-buckets metric_date (which is the source account-local day).
 */
@Entity
@Table(name = "workspace_reporting_settings")
public class ReportingSettings {

    public static final String DEFAULT_TIMEZONE = "UTC";
    public static final int DEFAULT_WEEK_START = 1;

    @Id
    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "display_timezone", nullable = false, length = 64)
    private String displayTimezone = DEFAULT_TIMEZONE;

    @Column(name = "week_start", nullable = false)
    private int weekStart = DEFAULT_WEEK_START;

    @Column(name = "updated_by")
    private UUID updatedBy;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ReportingSettings() {
    }

    public static ReportingSettings defaults(UUID workspaceId, UUID updatedBy, Instant now) {
        ReportingSettings settings = new ReportingSettings();
        settings.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId");
        settings.displayTimezone = DEFAULT_TIMEZONE;
        settings.weekStart = DEFAULT_WEEK_START;
        settings.updatedBy = updatedBy;
        settings.updatedAt = Objects.requireNonNull(now, "now");
        return settings;
    }

    public void update(String displayTimezone, Integer weekStart, UUID updatedBy, Instant now) {
        if (displayTimezone != null) {
            validateTimezone(displayTimezone);
            this.displayTimezone = displayTimezone;
        }
        if (weekStart != null) {
            validateWeekStart(weekStart);
            this.weekStart = weekStart;
        }
        this.updatedBy = updatedBy;
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    public static void validateTimezone(String timezone) {
        if (timezone == null || timezone.isBlank() || timezone.length() > 64) {
            throw new IllegalArgumentException("displayTimezone is invalid");
        }
        try {
            ZoneId.of(timezone);
        } catch (DateTimeException exception) {
            throw new IllegalArgumentException("displayTimezone is not a valid IANA time zone");
        }
    }

    public static void validateWeekStart(int weekStart) {
        if (weekStart < 1 || weekStart > 7) {
            throw new IllegalArgumentException("weekStart must be between 1 and 7");
        }
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public String getDisplayTimezone() {
        return displayTimezone;
    }

    public int getWeekStart() {
        return weekStart;
    }

    public UUID getUpdatedBy() {
        return updatedBy;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
