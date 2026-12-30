package com.affiliateos.backend.analytics.infrastructure;

import com.affiliateos.backend.analytics.domain.MetricRefreshRun;
import com.affiliateos.backend.analytics.domain.RefreshRunStatus;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface MetricRefreshRunRepository extends JpaRepository<MetricRefreshRun, UUID> {

    Optional<MetricRefreshRun> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    Optional<MetricRefreshRun> findFirstByWorkspaceIdAndIdempotencyKey(UUID workspaceId, String idempotencyKey);

    boolean existsByWorkspaceIdAndStatusIn(UUID workspaceId, Collection<RefreshRunStatus> statuses);

    Page<MetricRefreshRun> findAllByWorkspaceId(UUID workspaceId, Pageable pageable);

    Page<MetricRefreshRun> findAllByWorkspaceIdAndStatus(UUID workspaceId, RefreshRunStatus status, Pageable pageable);

    Optional<MetricRefreshRun> findFirstByWorkspaceIdOrderByCreatedAtDescIdDesc(UUID workspaceId);

    Optional<MetricRefreshRun> findFirstByWorkspaceIdAndStatusOrderByFinishedAtDescIdDesc(
            UUID workspaceId, RefreshRunStatus status);
}
