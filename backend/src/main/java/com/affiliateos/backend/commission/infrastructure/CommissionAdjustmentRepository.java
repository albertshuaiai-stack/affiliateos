package com.affiliateos.backend.commission.infrastructure;

import com.affiliateos.backend.commission.domain.*;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CommissionAdjustmentRepository extends JpaRepository<CommissionAdjustment, UUID> {

    List<CommissionAdjustment> findAllByWorkspaceIdAndStatusOrderByRequestedAtAsc(UUID workspaceId, CommissionAdjustmentStatus status);

    Optional<CommissionAdjustment> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
}
