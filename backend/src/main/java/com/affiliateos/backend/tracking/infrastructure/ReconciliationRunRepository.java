package com.affiliateos.backend.tracking.infrastructure;

import com.affiliateos.backend.tracking.domain.ReconciliationRun;

import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReconciliationRunRepository extends Repository<ReconciliationRun, UUID> {

    ReconciliationRun save(ReconciliationRun run);

    ReconciliationRun saveAndFlush(ReconciliationRun run);

    Optional<ReconciliationRun> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    List<ReconciliationRun> findAllByWorkspaceIdOrderByStartedAtDesc(UUID workspaceId, Pageable pageable);

    long countByWorkspaceIdAndStatus(UUID workspaceId,
            com.affiliateos.backend.tracking.domain.ReconciliationRunStatus status);
}
