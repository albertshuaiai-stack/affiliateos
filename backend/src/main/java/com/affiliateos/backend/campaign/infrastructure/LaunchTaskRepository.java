package com.affiliateos.backend.campaign.infrastructure;

import com.affiliateos.backend.campaign.domain.LaunchTask;
import com.affiliateos.backend.campaign.domain.LaunchTaskStatus;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LaunchTaskRepository extends JpaRepository<LaunchTask, UUID>, JpaSpecificationExecutor<LaunchTask> {

    Optional<LaunchTask> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from LaunchTask t where t.id = :id and t.workspaceId = :workspaceId")
    Optional<LaunchTask> findByIdAndWorkspaceIdForUpdate(UUID id, UUID workspaceId);

    boolean existsByWorkspaceIdAndCampaignIdAndActionAndPayloadDigestAndStatusIn(
            UUID workspaceId,
            UUID campaignId,
            com.affiliateos.backend.campaign.domain.LaunchTaskAction action,
            String payloadDigest,
            Collection<LaunchTaskStatus> statuses
    );

    List<LaunchTask> findAllByWorkspaceIdAndTrafficSourceAccountIdAndStatusInOrderByCreatedAtAsc(
            UUID workspaceId, UUID trafficSourceAccountId, Collection<LaunchTaskStatus> statuses);
}
