package com.affiliateos.backend.analytics.web;

import com.affiliateos.backend.analytics.application.RefreshRunView;

import org.springframework.data.domain.Page;

import java.util.List;

public record RefreshRunPageResponse(
        List<RefreshRunResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {

    public static RefreshRunPageResponse from(Page<RefreshRunView> page) {
        return new RefreshRunPageResponse(
                page.getContent().stream().map(RefreshRunResponse::from).toList(),
                page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
    }
}
