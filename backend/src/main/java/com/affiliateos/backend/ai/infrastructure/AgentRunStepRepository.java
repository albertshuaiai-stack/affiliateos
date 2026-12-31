package com.affiliateos.backend.ai.infrastructure;

import com.affiliateos.backend.ai.domain.AgentRunStep;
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

public interface AgentRunStepRepository extends JpaRepository<AgentRunStep, UUID> {

    List<AgentRunStep> findByRunIdOrderByStepIndexAsc(UUID runId);

    Page<AgentRunStep> findByRunIdAndWorkspaceId(UUID runId, UUID workspaceId, Pageable pageable);

    Optional<AgentRunStep> findByRunIdAndCallId(UUID runId, String callId);

    Optional<AgentRunStep> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    /** Row-lock the (runId, callId) step for idempotent tool-call handling (4.8.4). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from AgentRunStep s where s.runId = :runId and s.callId = :callId")
    Optional<AgentRunStep> findByRunIdAndCallIdForUpdate(@Param("runId") UUID runId, @Param("callId") String callId);

    Optional<AgentRunStep> findTopByRunIdOrderByStepIndexDesc(UUID runId);

    List<AgentRunStep> findByRunIdAndWorkspaceIdAndStatus(UUID runId, UUID workspaceId, AgentRunStep.Status status);
}
