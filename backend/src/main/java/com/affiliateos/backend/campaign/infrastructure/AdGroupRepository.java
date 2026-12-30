package com.affiliateos.backend.campaign.infrastructure;

import com.affiliateos.backend.campaign.domain.AdGroup;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AdGroupRepository extends Repository<AdGroup, UUID> {

    Optional<AdGroup> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from AdGroup g where g.id = :id and g.workspaceId = :workspaceId")
    Optional<AdGroup> findByIdAndWorkspaceIdForUpdate(UUID id, UUID workspaceId);

    List<AdGroup> findAllByWorkspaceIdAndCampaignIdOrderByCreatedAtAsc(UUID workspaceId, UUID campaignId);

    boolean existsByWorkspaceIdAndCampaignIdAndName(UUID workspaceId, UUID campaignId, String name);

    boolean existsByWorkspaceIdAndCampaignIdAndNameAndIdNot(
            UUID workspaceId, UUID campaignId, String name, UUID id);

    Optional<AdGroup> findByWorkspaceIdAndCampaignIdAndName(UUID workspaceId, UUID campaignId, String name);

    AdGroup save(AdGroup adGroup);

    AdGroup saveAndFlush(AdGroup adGroup);

    void flush();
}
