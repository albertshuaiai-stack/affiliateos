package com.affiliateos.backend.commission.infrastructure;

import com.affiliateos.backend.commission.domain.*;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CommissionAdjustmentRepository extends JpaRepository<CommissionAdjustment, UUID> {

    List<CommissionAdjustment> findAllByWorkspaceIdOrderByRequestedAtDesc(UUID workspaceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from CommissionAdjustment a where a.id = :id and a.workspaceId = :workspaceId")
    Optional<CommissionAdjustment> findByIdAndWorkspaceIdForUpdate(@Param("id") UUID id, @Param("workspaceId") UUID workspaceId);

    Optional<CommissionAdjustment> findByWorkspaceIdAndIdempotencyKey(UUID workspaceId, String idempotencyKey);

    List<CommissionAdjustment> findAllByWorkspaceIdAndStatusOrderByRequestedAtAsc(UUID workspaceId, CommissionAdjustmentStatus status);

    Optional<CommissionAdjustment> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
}
