package com.affiliateos.backend.analytics.web;

public record UpdateReportingSettingsRequest(
        String displayTimezone,
        Integer weekStart
) {
}
