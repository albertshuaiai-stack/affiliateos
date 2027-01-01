package com.affiliateos.backend.commission.infrastructure;

import com.affiliateos.backend.commission.domain.*;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CommissionReconciliationRecordRepository extends JpaRepository<CommissionReconciliationRecord, UUID> {

    List<CommissionReconciliationRecord> findAllByWorkspaceIdOrderByPeriodStartDescAsOfDesc(UUID workspaceId);

    List<CommissionReconciliationRecord> findAllByWorkspaceIdAndPeriodStartBetweenOrderByPeriodStartDesc(UUID workspaceId, LocalDate from, LocalDate to);

    Optional<CommissionReconciliationRecord> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
}
