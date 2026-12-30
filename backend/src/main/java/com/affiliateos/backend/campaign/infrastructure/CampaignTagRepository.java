package com.affiliateos.backend.campaign.infrastructure;

import com.affiliateos.backend.campaign.domain.CampaignTag;

import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.UUID;

public interface CampaignTagRepository extends Repository<CampaignTag, UUID> {

    List<CampaignTag> findAllByWorkspaceIdAndCampaignIdOrderByTagAsc(UUID workspaceId, UUID campaignId);

    void deleteAllByWorkspaceIdAndCampaignId(UUID workspaceId, UUID campaignId);

    CampaignTag save(CampaignTag tag);

    void flush();
}
