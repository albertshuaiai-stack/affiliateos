package com.affiliateos.backend.ai.infrastructure;

import com.affiliateos.backend.ai.domain.AiDecision;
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

public interface AiDecisionRepository extends JpaRepository<AiDecision, UUID>, JpaSpecificationExecutor<AiDecision> {

    Optional<AiDecision> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    Optional<AiDecision> findByWorkspaceIdAndDedupeKey(UUID workspaceId, String dedupeKey);

    Page<AiDecision> findByWorkspaceId(UUID workspaceId, Pageable pageable);

    Page<AiDecision> findByWorkspaceIdAndStatus(UUID workspaceId, AiDecision.Status status, Pageable pageable);

    Page<AiDecision> findByWorkspaceIdAndOperationClass(
            UUID workspaceId, com.affiliateos.backend.ai.domain.OperationClass operationClass, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from AiDecision d where d.id = :id and d.workspaceId = :workspaceId")
    Optional<AiDecision> findByIdAndWorkspaceIdForUpdate(@Param("id") UUID id, @Param("workspaceId") UUID workspaceId);

    /**
     * PB-3 retention mutex: transaction-scoped PostgreSQL advisory lock (released on
     * commit/rollback, so a crashed instance can never leave the lock held).
     */
    @Query(value = "SELECT pg_try_advisory_xact_lock(:lockKey)", nativeQuery = true)
    boolean tryAdvisoryXactLock(@Param("lockKey") long lockKey);
}
