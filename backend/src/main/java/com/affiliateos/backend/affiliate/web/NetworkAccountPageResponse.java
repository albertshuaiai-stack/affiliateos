package com.affiliateos.backend.affiliate.web;

import com.affiliateos.backend.affiliate.application.NetworkAccountView;

import org.springframework.data.domain.Page;

import java.util.List;

public record NetworkAccountPageResponse(
        List<NetworkAccountResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
    public static NetworkAccountPageResponse from(Page<NetworkAccountView> page) {
        return new NetworkAccountPageResponse(
                page.getContent().stream().map(NetworkAccountResponse::from).toList(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages()
        );
    }
}
