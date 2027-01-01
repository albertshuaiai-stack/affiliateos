package com.affiliateos.backend.commission.infrastructure;

import com.affiliateos.backend.commission.domain.*;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PayoutStatusHistoryRepository extends JpaRepository<PayoutStatusHistory, UUID> {

    List<PayoutStatusHistory> findAllByWorkspaceIdAndPayoutIdOrderByCreatedAtAsc(UUID workspaceId, UUID payoutId);
}
