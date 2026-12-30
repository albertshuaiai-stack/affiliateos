package com.affiliateos.backend.campaign.infrastructure;

import com.affiliateos.backend.campaign.domain.Campaign;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * Scoped-only repository (P2-1): no unscoped findById/findAll/deleteById is exposed.
 */
public interface CampaignRepository extends Repository<Campaign, UUID>, JpaSpecificationExecutor<Campaign> {

    Optional<Campaign> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Campaign c where c.id = :id and c.workspaceId = :workspaceId")
    Optional<Campaign> findByIdAndWorkspaceIdForUpdate(UUID id, UUID workspaceId);

    boolean existsByWorkspaceIdAndCode(UUID workspaceId, String code);

    Optional<Campaign> findByWorkspaceIdAndCode(UUID workspaceId, String code);

    Campaign save(Campaign campaign);

    Campaign saveAndFlush(Campaign campaign);

    void flush();
}
