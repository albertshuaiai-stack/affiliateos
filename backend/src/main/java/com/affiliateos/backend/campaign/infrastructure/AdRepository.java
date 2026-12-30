package com.affiliateos.backend.campaign.infrastructure;

import com.affiliateos.backend.campaign.domain.Ad;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AdRepository extends Repository<Ad, UUID> {

    Optional<Ad> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Ad a where a.id = :id and a.workspaceId = :workspaceId")
    Optional<Ad> findByIdAndWorkspaceIdForUpdate(UUID id, UUID workspaceId);

    List<Ad> findAllByWorkspaceIdAndCampaignIdOrderByCreatedAtAsc(UUID workspaceId, UUID campaignId);

    List<Ad> findAllByWorkspaceIdAndAdgroupIdOrderByCreatedAtAsc(UUID workspaceId, UUID adgroupId);

    boolean existsByWorkspaceIdAndAdgroupIdAndName(UUID workspaceId, UUID adgroupId, String name);

    Ad save(Ad ad);

    Ad saveAndFlush(Ad ad);

    void flush();
}
