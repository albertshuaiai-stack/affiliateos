package com.affiliateos.backend.integration.infrastructure;

import com.affiliateos.backend.integration.domain.IntegrationSyncRun;
import com.affiliateos.backend.integration.domain.SyncRunStatus;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface IntegrationSyncRunRepository
        extends JpaRepository<IntegrationSyncRun, UUID>,
        JpaSpecificationExecutor<IntegrationSyncRun> {

    Optional<IntegrationSyncRun> findByIdAndWorkspaceId(
            UUID syncRunId,
            UUID workspaceId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT r
            FROM IntegrationSyncRun r
            WHERE r.id = :syncRunId
              AND r.workspaceId = :workspaceId
            """)
    Optional<IntegrationSyncRun> findByIdAndWorkspaceIdForUpdate(
            @Param("syncRunId") UUID syncRunId,
            @Param("workspaceId") UUID workspaceId
    );

    boolean existsByWorkspaceIdAndConnectionIdAndStatusIn(
            UUID workspaceId,
            UUID connectionId,
            Collection<SyncRunStatus> statuses
    );
}
