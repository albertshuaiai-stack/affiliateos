package com.affiliateos.backend.ai.infrastructure;

import com.affiliateos.backend.ai.domain.AgentRun;
import jakarta.persistence.LockModeType;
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

    List<AgentRun> findByTaskIdOrderByAttemptDesc(UUID taskId);

    List<AgentRun> findByTaskIdAndWorkspaceIdOrderByAttemptAsc(UUID taskId, UUID workspaceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from AgentRun r where r.id = :id and r.workspaceId = :workspaceId")
    Optional<AgentRun> findByIdAndWorkspaceIdForUpdate(@Param("id") UUID id, @Param("workspaceId") UUID workspaceId);
}
