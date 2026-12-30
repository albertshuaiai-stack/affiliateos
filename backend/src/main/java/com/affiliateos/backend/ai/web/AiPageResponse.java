package com.affiliateos.backend.ai.web;

import org.springframework.data.domain.Page;

import java.util.List;

/** Pagination envelope used by the 4.8 control-plane API (design 4.8 §4.3). */
public record AiPageResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
    public static <T> AiPageResponse<T> from(Page<T> page) {
        return new AiPageResponse<>(
                page.getContent(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages());
    }
}
