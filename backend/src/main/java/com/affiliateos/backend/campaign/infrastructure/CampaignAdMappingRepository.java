package com.affiliateos.backend.campaign.infrastructure;

import com.affiliateos.backend.campaign.domain.CampaignAdMapping;
import com.affiliateos.backend.campaign.domain.MappingStatus;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CampaignAdMappingRepository
        extends JpaRepository<CampaignAdMapping, UUID>, JpaSpecificationExecutor<CampaignAdMapping> {

    Optional<CampaignAdMapping> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    Optional<CampaignAdMapping> findByWorkspaceIdAndTrafficSourceAndExternalAccountIdAndExternalCampaignIdAndExternalAdgroupIdAndExternalAdId(
            UUID workspaceId,
            String trafficSource,
            String externalAccountId,
            String externalCampaignId,
            String externalAdgroupId,
            String externalAdId
    );

    List<CampaignAdMapping> findAllByWorkspaceIdAndCampaignIdOrderByCreatedAtAsc(UUID workspaceId, UUID campaignId);

    List<CampaignAdMapping> findAllByWorkspaceIdAndCampaignIdAndMappingStatusOrderByCreatedAtAsc(
            UUID workspaceId, UUID campaignId, MappingStatus mappingStatus);

    boolean existsByWorkspaceIdAndTrafficSourceAndExternalAccountIdAndExternalCampaignIdAndExternalAdgroupIdAndExternalAdIdAndCampaignIdNot(
            UUID workspaceId,
            String trafficSource,
            String externalAccountId,
            String externalCampaignId,
            String externalAdgroupId,
            String externalAdId,
            UUID campaignId
    );
}
