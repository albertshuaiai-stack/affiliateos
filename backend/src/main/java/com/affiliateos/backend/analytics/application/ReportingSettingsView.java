package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.domain.ReportingSettings;

import java.time.Instant;
import java.util.UUID;

public record ReportingSettingsView(
        UUID workspaceId,
        String displayTimezone,
        int weekStart,
        UUID updatedBy,
        Instant updatedAt
) {

    public static ReportingSettingsView from(UUID workspaceId, ReportingSettings settings) {
        if (settings == null) {
            return new ReportingSettingsView(
                    workspaceId, ReportingSettings.DEFAULT_TIMEZONE,
                    ReportingSettings.DEFAULT_WEEK_START, null, null);
        }
        return new ReportingSettingsView(
                settings.getWorkspaceId(), settings.getDisplayTimezone(),
                settings.getWeekStart(), settings.getUpdatedBy(), settings.getUpdatedAt());
    }
}
