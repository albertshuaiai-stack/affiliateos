package com.affiliateos.backend.affiliate.web;

import com.affiliateos.backend.affiliate.application.OfferView;

import org.springframework.data.domain.Page;

import java.util.List;

public record OfferPageResponse(
        List<OfferResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
    public static OfferPageResponse from(Page<OfferView> page) {
        return new OfferPageResponse(
                page.getContent().stream().map(OfferResponse::from).toList(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages()
        );
    }
}
