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

public interface SettlementRepository extends JpaRepository<Settlement, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Settlement s where s.id = :id and s.workspaceId = :workspaceId")
    Optional<Settlement> findByIdAndWorkspaceIdForUpdate(@Param("id") UUID id, @Param("workspaceId") UUID workspaceId);

    Optional<Settlement> findByWorkspaceIdAndNetworkAccountIdAndCurrencyAndPeriodStartAndPeriodEndAndStatusNot(
            UUID workspaceId, UUID networkAccountId, String currency, LocalDate periodStart, LocalDate periodEnd, SettlementStatus excluded);

    Optional<Settlement> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    List<Settlement> findAllByWorkspaceIdOrderByPeriodStartDesc(UUID workspaceId);
}
