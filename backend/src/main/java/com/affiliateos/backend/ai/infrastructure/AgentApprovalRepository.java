package com.affiliateos.backend.ai.infrastructure;

import com.affiliateos.backend.ai.domain.AgentApproval;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AgentApprovalRepository extends JpaRepository<AgentApproval, UUID>, JpaSpecificationExecutor<AgentApproval> {

    Optional<AgentApproval> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    List<AgentApproval> findByDecisionIdOrderByCreatedAtDesc(UUID decisionId);

    Optional<AgentApproval> findFirstByDecisionIdAndStatusOrderByCreatedAtDesc(UUID decisionId, AgentApproval.Status status);

    Page<AgentApproval> findByWorkspaceIdAndStatus(UUID workspaceId, AgentApproval.Status status, Pageable pageable);

    List<AgentApproval> findByStatusAndExpiresAtLessThanEqual(
            AgentApproval.Status status, Instant now, Pageable pageable);

    Page<AgentApproval> findByWorkspaceId(UUID workspaceId, Pageable pageable);

    long countByStatus(AgentApproval.Status status);

    @Query("select min(a.createdAt) from AgentApproval a where a.status = :status")
    Instant findMinCreatedAtByStatus(@Param("status") AgentApproval.Status status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from AgentApproval a where a.id = :id and a.workspaceId = :workspaceId")
    Optional<AgentApproval> findByIdAndWorkspaceIdForUpdate(@Param("id") UUID id, @Param("workspaceId") UUID workspaceId);

    /** Latest approval for a run tool-call step in a given status (4.8.4 gateway). */
    Optional<AgentApproval> findFirstByStepIdAndWorkspaceIdAndStatusOrderByCreatedAtDesc(
            UUID stepId, UUID workspaceId, AgentApproval.Status status);

    /** Pending approvals bound to a run (used when a WAITING_APPROVAL task is cancelled). */
    List<AgentApproval> findByWorkspaceIdAndTargetResourceTypeAndTargetResourceIdAndStatus(
            UUID workspaceId, String targetResourceType, UUID targetResourceId, AgentApproval.Status status);
}
