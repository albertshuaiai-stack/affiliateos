package com.affiliateos.backend.affiliate.web;

import com.affiliateos.backend.affiliate.application.CommissionRuleView;

import org.springframework.data.domain.Page;

import java.util.List;

public record CommissionRulePageResponse(
        List<CommissionRuleResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
    public static CommissionRulePageResponse from(Page<CommissionRuleView> page) {
        return new CommissionRulePageResponse(
                page.getContent().stream().map(CommissionRuleResponse::from).toList(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages()
        );
    }
}
