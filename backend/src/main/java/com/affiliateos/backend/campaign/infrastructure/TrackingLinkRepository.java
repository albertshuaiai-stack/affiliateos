package com.affiliateos.backend.campaign.infrastructure;

import com.affiliateos.backend.campaign.domain.TrackingLink;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TrackingLinkRepository extends Repository<TrackingLink, UUID> {

    Optional<TrackingLink> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from TrackingLink l where l.id = :id and l.workspaceId = :workspaceId")
    Optional<TrackingLink> findByIdAndWorkspaceIdForUpdate(UUID id, UUID workspaceId);

    Optional<TrackingLink> findByShortCode(String shortCode);

    boolean existsByShortCode(String shortCode);

    List<TrackingLink> findAllByWorkspaceIdAndCampaignIdOrderByCreatedAtAsc(UUID workspaceId, UUID campaignId);

    TrackingLink save(TrackingLink link);

    TrackingLink saveAndFlush(TrackingLink link);

    void flush();
}
