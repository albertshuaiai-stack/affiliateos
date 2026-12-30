package com.affiliateos.backend.campaign.infrastructure;

import com.affiliateos.backend.campaign.domain.AdGroup;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AdGroupRepository extends JpaRepository<AdGroup, UUID> {

    Optional<AdGroup> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from AdGroup g where g.id = :id and g.workspaceId = :workspaceId")
    Optional<AdGroup> findByIdAndWorkspaceIdForUpdate(UUID id, UUID workspaceId);

    List<AdGroup> findAllByWorkspaceIdAndCampaignIdOrderByCreatedAtAsc(UUID workspaceId, UUID campaignId);

    boolean existsByWorkspaceIdAndCampaignIdAndName(UUID workspaceId, UUID campaignId, String name);

    Optional<AdGroup> findByWorkspaceIdAndCampaignIdAndName(UUID workspaceId, UUID campaignId, String name);
}
