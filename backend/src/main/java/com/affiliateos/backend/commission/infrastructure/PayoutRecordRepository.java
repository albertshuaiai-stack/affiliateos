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

public interface PayoutRecordRepository extends JpaRepository<PayoutRecord, UUID> {

    List<PayoutRecord> findAllByWorkspaceIdAndSettlementIdOrderByPaidAtDesc(UUID workspaceId, UUID settlementId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PayoutRecord p where p.id = :id and p.workspaceId = :workspaceId")
    Optional<PayoutRecord> findByIdAndWorkspaceIdForUpdate(@Param("id") UUID id, @Param("workspaceId") UUID workspaceId);

    List<PayoutRecord> findAllByWorkspaceIdAndSettlementIdAndStatus(UUID workspaceId, UUID settlementId, PayoutStatus status);

    Optional<PayoutRecord> findByWorkspaceIdAndNetworkAccountIdAndExternalPayoutIdAndStatus(
            UUID workspaceId, UUID networkAccountId, String externalPayoutId, PayoutStatus status);

    Optional<PayoutRecord> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    List<PayoutRecord> findAllByWorkspaceIdOrderByPaidAtDesc(UUID workspaceId);
}
