package com.affiliateos.backend.ai.infrastructure;

import com.affiliateos.backend.ai.domain.AgentRunStep;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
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

    /**
     * PB-3 retention: finished steps older than the cutoff that are not referenced by an
     * approval or a usage record (both FKs are RESTRICT; a step still bound to an approval
     * or usage row is kept).
     */
    @Query(value = "SELECT COUNT(*) FROM agent_run_steps s WHERE s.finished_at IS NOT NULL "
            + "AND s.finished_at < :cutoff "
            + "AND NOT EXISTS (SELECT 1 FROM agent_approvals a WHERE a.step_id = s.id) "
            + "AND NOT EXISTS (SELECT 1 FROM model_usage_records u WHERE u.step_id = s.id)", nativeQuery = true)
    long countExpired(@Param("cutoff") OffsetDateTime cutoff);

    @Modifying
    @Query(value = "DELETE FROM agent_run_steps WHERE id IN (SELECT s.id FROM agent_run_steps s "
            + "WHERE s.finished_at IS NOT NULL AND s.finished_at < :cutoff "
            + "AND NOT EXISTS (SELECT 1 FROM agent_approvals a WHERE a.step_id = s.id) "
            + "AND NOT EXISTS (SELECT 1 FROM model_usage_records u WHERE u.step_id = s.id) LIMIT :batch)",
            nativeQuery = true)
    int deleteExpired(@Param("cutoff") OffsetDateTime cutoff, @Param("batch") int batch);
}
