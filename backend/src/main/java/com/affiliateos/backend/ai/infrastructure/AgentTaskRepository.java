package com.affiliateos.backend.ai.infrastructure;

import com.affiliateos.backend.ai.domain.AgentTask;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface AgentTaskRepository extends JpaRepository<AgentTask, UUID>, JpaSpecificationExecutor<AgentTask> {

    Optional<AgentTask> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    Optional<AgentTask> findByWorkspaceIdAndIdempotencyKey(UUID workspaceId, String idempotencyKey);

    Page<AgentTask> findByWorkspaceId(UUID workspaceId, Pageable pageable);

    Page<AgentTask> findByStatus(AgentTask.Status status, Pageable pageable);

    Page<AgentTask> findByWorkspaceIdAndStatus(UUID workspaceId, AgentTask.Status status, Pageable pageable);

    Page<AgentTask> findByWorkspaceIdAndRequestedBy(UUID workspaceId, UUID requestedBy, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from AgentTask t where t.id = :id and t.workspaceId = :workspaceId")
    Optional<AgentTask> findByIdAndWorkspaceIdForUpdate(@Param("id") UUID id, @Param("workspaceId") UUID workspaceId);
}
