package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.campaign.api.CampaignMappingLookup;
import com.affiliateos.backend.campaign.domain.CampaignAdMapping;
import com.affiliateos.backend.campaign.domain.MappingStatus;
import com.affiliateos.backend.campaign.infrastructure.CampaignAdMappingRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class CampaignMappingLookupImpl implements CampaignMappingLookup {

    private final CampaignAdMappingRepository mappingRepository;

    public CampaignMappingLookupImpl(CampaignAdMappingRepository mappingRepository) {
        this.mappingRepository = mappingRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public List<MappingSnapshot> findMappings(
            UUID workspaceId,
            String trafficSource,
            String externalAccountId,
            String externalCampaignId,
            String externalAdgroupId
    ) {
        String adgroup = externalAdgroupId == null ? "" : externalAdgroupId;
        return mappingRepository
                .findAllByWorkspaceIdAndTrafficSourceAndExternalAccountIdAndExternalCampaignIdAndExternalAdgroupIdOrderByCreatedAtAsc(
                        workspaceId, trafficSource, externalAccountId, externalCampaignId, adgroup)
                .stream().map(CampaignMappingLookupImpl::snapshot).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsMappingForOtherAccount(
            UUID workspaceId,
            String trafficSource,
            String externalCampaignId,
            String externalAdgroupId,
            String externalAccountId
    ) {
        String adgroup = externalAdgroupId == null ? "" : externalAdgroupId;
        return mappingRepository
                .existsByWorkspaceIdAndTrafficSourceAndExternalCampaignIdAndExternalAdgroupIdAndExternalAccountIdNot(
                        workspaceId, trafficSource, externalCampaignId, adgroup, externalAccountId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MappingSnapshot> findActiveMappingsForAccount(
            UUID workspaceId,
            String trafficSource,
            String externalAccountId
    ) {
        return mappingRepository
                .findAllByWorkspaceIdAndTrafficSourceAndExternalAccountIdAndMappingStatusOrderByCreatedAtAsc(
                        workspaceId, trafficSource, externalAccountId, MappingStatus.ACTIVE)
                .stream().map(CampaignMappingLookupImpl::snapshot).toList();
    }

    private static MappingSnapshot snapshot(CampaignAdMapping mapping) {
        return new MappingSnapshot(
                mapping.getId(),
                mapping.getWorkspaceId(),
                mapping.getTrafficSource(),
                mapping.getExternalAccountId(),
                mapping.getExternalCampaignId(),
                mapping.getExternalAdgroupId(),
                mapping.getExternalAdId(),
                mapping.getCampaignId(),
                mapping.getAdgroupId(),
                mapping.getAdId(),
                mapping.getOfferId(),
                mapping.getMappingStatus() == null ? null : mapping.getMappingStatus().name());
    }
}
