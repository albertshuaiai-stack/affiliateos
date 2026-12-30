package com.affiliateos.backend.campaign.web;

import com.affiliateos.backend.campaign.application.CampaignDetailView;

import java.util.List;

public record CampaignDetailResponse(
        CampaignResponse campaign,
        OfferSummaryResponse offer,
        List<MappingResponse> mappings
) {
    public static CampaignDetailResponse from(CampaignDetailView view) {
        return new CampaignDetailResponse(
                CampaignResponse.from(view.campaign()),
                OfferSummaryResponse.from(view.offer()),
                view.mappings().stream().map(MappingResponse::from).toList()
        );
    }
}
