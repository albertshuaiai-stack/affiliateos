package com.affiliateos.backend.campaign.infrastructure;

import com.affiliateos.backend.campaign.domain.LaunchTaskResult;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface LaunchTaskResultRepository extends JpaRepository<LaunchTaskResult, UUID> {

    Optional<LaunchTaskResult> findByWorkspaceIdAndTaskId(UUID workspaceId, UUID taskId);

    boolean existsByWorkspaceIdAndTaskId(UUID workspaceId, UUID taskId);
}
