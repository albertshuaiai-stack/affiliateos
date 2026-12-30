package com.affiliateos.backend.ai.infrastructure;

import com.affiliateos.backend.ai.domain.AgentTaskOutbox;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AgentTaskOutboxRepository extends JpaRepository<AgentTaskOutbox, UUID> {

    Optional<AgentTaskOutbox> findByWorkspaceIdAndDedupeKey(UUID workspaceId, String dedupeKey);

    List<AgentTaskOutbox> findByTaskIdOrderByCreatedAtAsc(UUID taskId);

    long countByTaskId(UUID taskId);

    List<AgentTaskOutbox> findByTaskIdAndEventTypeOrderByCreatedAtAsc(UUID taskId, AgentTaskOutbox.EventType eventType);

    /**
     * Claim batch: PENDING events whose available_at has passed, oldest first,
     * skipping rows locked by other workers (SKIP LOCKED). Callers claim each
     * row through the domain entity (attempts++, lease) in the same transaction.
     */
    @Query(value = """
            SELECT * FROM agent_task_outbox
            WHERE status = 'PENDING' AND available_at <= now()
            ORDER BY available_at ASC, created_at ASC
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<AgentTaskOutbox> findClaimableForUpdate(@Param("limit") int limit);
}
