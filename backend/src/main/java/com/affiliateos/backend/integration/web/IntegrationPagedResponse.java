package com.affiliateos.backend.integration.web;

import org.springframework.data.domain.Page;

import java.util.List;

/**
 * Uniform page envelope for 4.11 collections:
 * {@code {content, page, size, totalElements, totalPages}}.
 */
public record IntegrationPagedResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {

    public static <S, T> IntegrationPagedResponse<T> from(
            Page<S> page,
            java.util.function.Function<S, T> mapper
    ) {
        return new IntegrationPagedResponse<>(
                page.getContent().stream().map(mapper).toList(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages()
        );
    }
}
