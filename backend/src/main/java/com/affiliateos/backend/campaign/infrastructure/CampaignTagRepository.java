package com.affiliateos.backend.campaign.infrastructure;

import com.affiliateos.backend.campaign.domain.CampaignTag;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface CampaignTagRepository extends JpaRepository<CampaignTag, UUID> {

    List<CampaignTag> findAllByWorkspaceIdAndCampaignIdOrderByTagAsc(UUID workspaceId, UUID campaignId);

    void deleteAllByWorkspaceIdAndCampaignId(UUID workspaceId, UUID campaignId);
}
