package com.affiliateos.backend.analytics.web;

import com.affiliateos.backend.analytics.application.AnalyticsExportViews.Job;

import org.springframework.data.domain.Page;

import java.util.List;

public record ExportJobPageResponse(
        List<Job> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {

    public static ExportJobPageResponse from(Page<Job> page) {
        return new ExportJobPageResponse(
                page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }
}
