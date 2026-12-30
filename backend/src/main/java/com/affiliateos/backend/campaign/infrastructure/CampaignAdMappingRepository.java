package com.affiliateos.backend.campaign.infrastructure;

import com.affiliateos.backend.campaign.domain.CampaignAdMapping;
import com.affiliateos.backend.campaign.domain.MappingStatus;

import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CampaignAdMappingRepository
        extends Repository<CampaignAdMapping, UUID>, JpaSpecificationExecutor<CampaignAdMapping> {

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

    List<CampaignAdMapping> findAllByWorkspaceIdAndTrafficSourceAndExternalAccountIdAndMappingStatusOrderByCreatedAtAsc(
            UUID workspaceId,
            String trafficSource,
            String externalAccountId,
            MappingStatus mappingStatus
    );

    List<CampaignAdMapping> findAllByWorkspaceIdAndTrafficSourceAndExternalAccountIdAndExternalCampaignIdAndExternalAdgroupIdOrderByCreatedAtAsc(
            UUID workspaceId,
            String trafficSource,
            String externalAccountId,
            String externalCampaignId,
            String externalAdgroupId
    );

    boolean existsByWorkspaceIdAndTrafficSourceAndExternalCampaignIdAndExternalAdgroupIdAndExternalAccountIdNot(
            UUID workspaceId,
            String trafficSource,
            String externalCampaignId,
            String externalAdgroupId,
            String externalAccountId
    );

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

    CampaignAdMapping save(CampaignAdMapping mapping);

    CampaignAdMapping saveAndFlush(CampaignAdMapping mapping);

    void flush();
}
