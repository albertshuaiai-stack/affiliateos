package com.affiliateos.backend.analytics.web;

import com.affiliateos.backend.analytics.application.ReportingSettingsView;

import java.time.Instant;
import java.util.UUID;

public record ReportingSettingsResponse(
        UUID workspaceId,
        String displayTimezone,
        int weekStart,
        UUID updatedBy,
        Instant updatedAt
) {

    public static ReportingSettingsResponse from(ReportingSettingsView view) {
        return new ReportingSettingsResponse(
                view.workspaceId(), view.displayTimezone(), view.weekStart(),
                view.updatedBy(), view.updatedAt());
    }
}
