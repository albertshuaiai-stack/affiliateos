package com.affiliateos.backend.analytics.web;

import java.util.Map;

public record ExportRequest(
        String reportType,
        Map<String, Object> params
) {
}
