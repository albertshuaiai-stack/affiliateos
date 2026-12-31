package com.affiliateos.backend.analytics.web;

import com.affiliateos.backend.analytics.application.AnalyticsAnomalyView;

import org.springframework.data.domain.Page;

import java.util.List;

public record AnomalyPageResponse(
        List<AnalyticsAnomalyView> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {

    public static AnomalyPageResponse from(Page<AnalyticsAnomalyView> page) {
        return new AnomalyPageResponse(
                page.getContent(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }
}
