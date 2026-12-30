package com.affiliateos.backend.campaign.web;

import com.affiliateos.backend.campaign.application.CampaignView;

import org.springframework.data.domain.Page;

import java.util.List;

public record CampaignPageResponse(
        List<CampaignResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
    public static CampaignPageResponse from(Page<CampaignView> page) {
        return new CampaignPageResponse(
                page.getContent().stream().map(CampaignResponse::from).toList(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages()
        );
    }
}
