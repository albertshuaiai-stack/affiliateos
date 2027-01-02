package com.affiliateos.backend.ai.infrastructure;

import com.affiliateos.backend.ai.domain.AgentRun;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.OffsetDateTime;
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

    long countByStatus(AgentRun.Status status);

    @Query("select min(r.startedAt) from AgentRun r where r.status = :status")
    Instant findMinStartedAtByStatus(@Param("status") AgentRun.Status status);

    /**
     * PB-3 retention (4.8.8 P2 ①): terminal runs older than the cutoff that are not
     * referenced by any step, usage record, outbox event, Decision, or by any
     * agent_tasks.final_run_id (tasks are never auto-deleted; a run that is the final
     * run of a task, or the source of a retained Decision, is kept - no dangling
     * task->run reference).
     */
    @Query(value = "SELECT COUNT(*) FROM agent_runs r WHERE r.finished_at IS NOT NULL AND r.finished_at < :cutoff "
            + "AND r.status IN ('SUCCEEDED','FAILED','CANCELLED','TIMED_OUT') "
            + "AND NOT EXISTS (SELECT 1 FROM agent_run_steps s WHERE s.run_id = r.id) "
            + "AND NOT EXISTS (SELECT 1 FROM model_usage_records u WHERE u.run_id = r.id) "
            + "AND NOT EXISTS (SELECT 1 FROM agent_task_outbox o WHERE o.run_id = r.id) "
            + "AND NOT EXISTS (SELECT 1 FROM ai_decisions d WHERE d.agent_run_id = r.id) "
            + "AND NOT EXISTS (SELECT 1 FROM agent_tasks t WHERE t.final_run_id = r.id)", nativeQuery = true)
    long countExpired(@Param("cutoff") OffsetDateTime cutoff);

    @Modifying
    @Query(value = "DELETE FROM agent_runs WHERE id IN (SELECT r.id FROM agent_runs r "
            + "WHERE r.finished_at IS NOT NULL AND r.finished_at < :cutoff "
            + "AND r.status IN ('SUCCEEDED','FAILED','CANCELLED','TIMED_OUT') "
            + "AND NOT EXISTS (SELECT 1 FROM agent_run_steps s WHERE s.run_id = r.id) "
            + "AND NOT EXISTS (SELECT 1 FROM model_usage_records u WHERE u.run_id = r.id) "
            + "AND NOT EXISTS (SELECT 1 FROM agent_task_outbox o WHERE o.run_id = r.id) "
            + "AND NOT EXISTS (SELECT 1 FROM ai_decisions d WHERE d.agent_run_id = r.id) "
            + "AND NOT EXISTS (SELECT 1 FROM agent_tasks t WHERE t.final_run_id = r.id) LIMIT :batch)",
            nativeQuery = true)
    int deleteExpired(@Param("cutoff") OffsetDateTime cutoff, @Param("batch") int batch);
}
