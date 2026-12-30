package com.affiliateos.backend.automation.web;

import com.affiliateos.backend.automation.application.TaskRunView;

import org.springframework.data.domain.Page;

import java.util.List;

public record TaskRunPageResponse(
        List<TaskRunResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
    public static TaskRunPageResponse from(Page<TaskRunView> page) {
        return new TaskRunPageResponse(
                page.getContent().stream().map(TaskRunResponse::from).toList(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages()
        );
    }
}
