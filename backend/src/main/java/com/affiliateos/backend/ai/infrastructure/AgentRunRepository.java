package com.affiliateos.backend.ai.infrastructure;

import com.affiliateos.backend.ai.domain.AgentRun;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AgentRunRepository extends JpaRepository<AgentRun, UUID> {

    Optional<AgentRun> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    Optional<AgentRun> findByTaskIdAndAttempt(UUID taskId, int attempt);

    Optional<AgentRun> findFirstByTaskIdOrderByAttemptDesc(UUID taskId);

    Optional<AgentRun> findFirstByTaskIdAndWorkspaceIdOrderByAttemptDesc(UUID taskId, UUID workspaceId);

    Optional<AgentRun> findFirstByTaskIdAndWorkspaceIdAndStatusOrderByAttemptDesc(
            UUID taskId, UUID workspaceId, AgentRun.Status status);

    List<AgentRun> findByTaskIdOrderByAttemptDesc(UUID taskId);

    List<AgentRun> findByTaskIdAndWorkspaceIdOrderByAttemptAsc(UUID taskId, UUID workspaceId);

    Page<AgentRun> findByTaskIdAndWorkspaceId(UUID taskId, UUID workspaceId, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from AgentRun r where r.id = :id and r.workspaceId = :workspaceId")
    Optional<AgentRun> findByIdAndWorkspaceIdForUpdate(@Param("id") UUID id, @Param("workspaceId") UUID workspaceId);
}
