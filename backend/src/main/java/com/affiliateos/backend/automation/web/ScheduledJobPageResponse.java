package com.affiliateos.backend.automation.web;

import com.affiliateos.backend.automation.application.ScheduledJobView;

import org.springframework.data.domain.Page;

import java.util.List;

public record ScheduledJobPageResponse(
        List<ScheduledJobResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
    public static ScheduledJobPageResponse from(Page<ScheduledJobView> page) {
        return new ScheduledJobPageResponse(
                page.getContent().stream().map(ScheduledJobResponse::from).toList(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages()
        );
    }
}
