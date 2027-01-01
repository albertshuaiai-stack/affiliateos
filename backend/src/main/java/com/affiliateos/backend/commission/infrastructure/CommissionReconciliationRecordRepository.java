package com.affiliateos.backend.commission.infrastructure;

import com.affiliateos.backend.commission.domain.*;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CommissionReconciliationRecordRepository extends JpaRepository<CommissionReconciliationRecord, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from CommissionReconciliationRecord r where r.id = :id and r.workspaceId = :workspaceId")
    Optional<CommissionReconciliationRecord> findByIdAndWorkspaceIdForUpdate(@Param("id") UUID id, @Param("workspaceId") UUID workspaceId);

    boolean existsByWorkspaceIdAndNetworkAccountIdAndCurrencyAndPeriodStartAndPeriodEndAndComparisonScopeAndAsOf(
            UUID workspaceId, UUID networkAccountId, String currency, LocalDate periodStart, LocalDate periodEnd, CommissionReconScope comparisonScope, Instant asOf);

    List<CommissionReconciliationRecord> findAllByWorkspaceIdOrderByPeriodStartDescAsOfDesc(UUID workspaceId);

    List<CommissionReconciliationRecord> findAllByWorkspaceIdAndPeriodStartBetweenOrderByPeriodStartDesc(UUID workspaceId, LocalDate from, LocalDate to);

    Optional<CommissionReconciliationRecord> findByIdAndWorkspaceId(UUID id, UUID workspaceId);
}
