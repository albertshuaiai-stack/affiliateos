package com.affiliateos.backend.commission.infrastructure;

import com.affiliateos.backend.commission.domain.*;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SettlementItemRepository extends JpaRepository<SettlementItem, UUID> {

    List<SettlementItem> findAllByWorkspaceIdAndStatus(UUID workspaceId, SettlementItemStatus status);

    List<SettlementItem> findAllBySettlementIdAndStatus(UUID settlementId, SettlementItemStatus status);

    List<SettlementItem> findAllBySettlementId(UUID settlementId);
}
