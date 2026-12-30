package com.affiliateos.backend.campaign.infrastructure;

import com.affiliateos.backend.campaign.domain.Placement;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PlacementRepository extends Repository<Placement, UUID> {

    Optional<Placement> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Placement p where p.id = :id and p.workspaceId = :workspaceId")
    Optional<Placement> findByIdAndWorkspaceIdForUpdate(UUID id, UUID workspaceId);

    List<Placement> findAllByWorkspaceIdAndCampaignIdOrderByCreatedAtAsc(UUID workspaceId, UUID campaignId);

    boolean existsByWorkspaceIdAndCampaignIdAndName(UUID workspaceId, UUID campaignId, String name);

    boolean existsByWorkspaceIdAndCampaignIdAndNameAndIdNot(
            UUID workspaceId, UUID campaignId, String name, UUID id);

    Placement save(Placement placement);

    Placement saveAndFlush(Placement placement);

    void flush();
}
