package com.affiliateos.backend.campaign.application;

import java.util.List;

public record CampaignDetailView(
        CampaignView campaign,
        OfferSummaryView offer,
        List<MappingView> mappings
) {
}
