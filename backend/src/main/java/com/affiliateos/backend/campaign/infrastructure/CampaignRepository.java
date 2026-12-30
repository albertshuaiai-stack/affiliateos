package com.affiliateos.backend.campaign.infrastructure;

import com.affiliateos.backend.campaign.domain.Campaign;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface CampaignRepository extends JpaRepository<Campaign, UUID>, JpaSpecificationExecutor<Campaign> {

    Optional<Campaign> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Campaign c where c.id = :id and c.workspaceId = :workspaceId")
    Optional<Campaign> findByIdAndWorkspaceIdForUpdate(UUID id, UUID workspaceId);

    boolean existsByWorkspaceIdAndCode(UUID workspaceId, String code);

    Optional<Campaign> findByWorkspaceIdAndCode(UUID workspaceId, String code);
}
