package com.affiliateos.backend.commission.infrastructure;

import com.affiliateos.backend.commission.domain.*;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CommissionTransactionRepository extends JpaRepository<CommissionTransaction, UUID> {

    List<CommissionTransaction> findAllByWorkspaceIdOrderByMetricDateDescOccurredAtDescEntrySeqDesc(UUID workspaceId);

    List<CommissionTransaction> findAllByWorkspaceIdAndConversionIdOrderByEntrySeqAsc(UUID workspaceId, UUID conversionId);

    Optional<CommissionTransaction> findByWorkspaceIdAndIdempotencyKey(UUID workspaceId, String idempotencyKey);

    Optional<CommissionTransaction> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    List<CommissionTransaction> findAllByWorkspaceIdAndNetworkAccountIdAndCurrencyAndStatusInOrderByMetricDateAscEntrySeqAsc(
            UUID workspaceId, UUID networkAccountId, String currency, List<CommissionEntryStatus> statuses);
}
