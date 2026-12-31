package com.affiliateos.backend.analytics.infrastructure;

import com.affiliateos.backend.analytics.domain.ExportJob;
import com.affiliateos.backend.analytics.domain.ExportJobStatus;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ExportJobRepository extends JpaRepository<ExportJob, UUID> {

    Optional<ExportJob> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    Optional<ExportJob> findFirstByWorkspaceIdAndIdempotencyKey(UUID workspaceId, String idempotencyKey);

    Page<ExportJob> findAllByWorkspaceId(UUID workspaceId, Pageable pageable);

    Page<ExportJob> findAllByWorkspaceIdAndStatus(UUID workspaceId, ExportJobStatus status, Pageable pageable);

    List<ExportJob> findTop20ByStatusOrderByCreatedAtAsc(ExportJobStatus status);

    List<ExportJob> findTop20ByStatusAndExpiresAtBeforeOrderByExpiresAtAsc(
            ExportJobStatus status, Instant now);

    long countByWorkspaceIdAndCreatedAtGreaterThanEqual(UUID workspaceId, Instant since);

    long countByWorkspaceIdAndStatus(UUID workspaceId, ExportJobStatus status);
}
