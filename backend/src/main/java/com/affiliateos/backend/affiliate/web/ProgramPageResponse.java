package com.affiliateos.backend.affiliate.web;

import com.affiliateos.backend.affiliate.application.ProgramView;

import org.springframework.data.domain.Page;

import java.util.List;

public record ProgramPageResponse(
        List<ProgramResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
    public static ProgramPageResponse from(Page<ProgramView> page) {
        return new ProgramPageResponse(
                page.getContent().stream().map(ProgramResponse::from).toList(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages()
        );
    }
}
