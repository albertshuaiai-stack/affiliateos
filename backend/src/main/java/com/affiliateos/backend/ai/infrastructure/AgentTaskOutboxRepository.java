package com.affiliateos.backend.ai.infrastructure;

import com.affiliateos.backend.ai.domain.AgentTaskOutbox;
import jakarta.persistence.LockModeType;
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

public interface AgentTaskOutboxRepository extends JpaRepository<AgentTaskOutbox, UUID> {

    Optional<AgentTaskOutbox> findByWorkspaceIdAndDedupeKey(UUID workspaceId, String dedupeKey);

    List<AgentTaskOutbox> findByTaskIdOrderByCreatedAtAsc(UUID taskId);

    long countByTaskId(UUID taskId);

    long countByStatus(AgentTaskOutbox.Status status);

    @Query("select min(o.availableAt) from AgentTaskOutbox o where o.status = :status")
    Instant findMinAvailableAtByStatus(@Param("status") AgentTaskOutbox.Status status);

    /** PB-3 retention: DELIVERED outbox events older than the cutoff. */
    @Query(value = "SELECT COUNT(*) FROM agent_task_outbox WHERE status = 'DELIVERED' AND updated_at < :cutoff",
            nativeQuery = true)
    long countDeliveredBefore(@Param("cutoff") OffsetDateTime cutoff);

    @Modifying
    @Query(value = "DELETE FROM agent_task_outbox WHERE id IN ("
            + "SELECT id FROM agent_task_outbox WHERE status = 'DELIVERED' AND updated_at < :cutoff LIMIT :batch)",
            nativeQuery = true)
    int deleteDeliveredBefore(@Param("cutoff") OffsetDateTime cutoff, @Param("batch") int batch);

    List<AgentTaskOutbox> findByTaskIdAndEventTypeOrderByCreatedAtAsc(UUID taskId, AgentTaskOutbox.EventType eventType);

    /**
     * Claim batch (P1-2 boundary semantics, inclusive):
     *  - PENDING with available_at <= :now, or
     *  - CLAIMED with lease_expires_at <= :now and attempts < max_attempts (crashed-worker reclaim).
     * Compared with the worker clock passed in (microsecond-truncated OffsetDateTime),
     * oldest first, skipping rows locked by other workers (SKIP LOCKED).
     * The domain AgentTaskOutbox.claim() guard uses the identical inclusive comparisons.
     */
    @Query(value = """
            SELECT * FROM agent_task_outbox
            WHERE (status = 'PENDING' AND available_at <= :now)
               OR (status = 'CLAIMED' AND lease_expires_at IS NOT NULL
                   AND lease_expires_at <= :now AND attempts < max_attempts)
            ORDER BY available_at ASC, created_at ASC
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<AgentTaskOutbox> findClaimableForUpdate(@Param("now") OffsetDateTime now, @Param("limit") int limit);

    /** Row-lock an event before mutating it (owner/lease check in the same transaction). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from AgentTaskOutbox o where o.id = :id")
    Optional<AgentTaskOutbox> findByIdForUpdate(@Param("id") UUID id);

    /**
     * CLAIMED events whose lease expired with no attempts left: they can never be
     * reclaimed, so the sweeper marks them DEAD and fails the task (P2-①, 4.8.4).
     */
    @Query(value = """
            SELECT * FROM agent_task_outbox
            WHERE status = 'CLAIMED' AND lease_expires_at IS NOT NULL AND lease_expires_at <= :now
              AND attempts >= max_attempts
            ORDER BY lease_expires_at ASC
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<AgentTaskOutbox> findExhaustedClaimsForUpdate(@Param("now") OffsetDateTime now, @Param("limit") int limit);
}
