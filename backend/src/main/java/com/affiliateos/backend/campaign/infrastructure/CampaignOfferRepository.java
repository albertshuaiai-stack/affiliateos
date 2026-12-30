package com.affiliateos.backend.campaign.infrastructure;

import com.affiliateos.backend.campaign.domain.CampaignOffer;
import com.affiliateos.backend.campaign.domain.CampaignOfferRole;
import com.affiliateos.backend.campaign.domain.CampaignOfferStatus;

import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CampaignOfferRepository extends Repository<CampaignOffer, UUID> {

    List<CampaignOffer> findAllByWorkspaceIdAndCampaignIdOrderByCreatedAtAsc(UUID workspaceId, UUID campaignId);

    Optional<CampaignOffer> findByWorkspaceIdAndCampaignIdAndOfferId(UUID workspaceId, UUID campaignId, UUID offerId);

    Optional<CampaignOffer> findByWorkspaceIdAndCampaignIdAndRoleAndStatus(
            UUID workspaceId, UUID campaignId, CampaignOfferRole role, CampaignOfferStatus status);

    CampaignOffer save(CampaignOffer offer);

    CampaignOffer saveAndFlush(CampaignOffer offer);

    void flush();
}
