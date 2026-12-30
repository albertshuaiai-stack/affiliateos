package com.affiliateos.backend.campaign.infrastructure;

import com.affiliateos.backend.campaign.domain.LaunchTaskResult;

import org.springframework.data.repository.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * Immutable result rows: save + workspace-scoped queries only (P2-1).
 */
public interface LaunchTaskResultRepository extends Repository<LaunchTaskResult, UUID> {

    LaunchTaskResult save(LaunchTaskResult result);

    Optional<LaunchTaskResult> findByWorkspaceIdAndTaskId(UUID workspaceId, UUID taskId);

    boolean existsByWorkspaceIdAndTaskId(UUID workspaceId, UUID taskId);
}
