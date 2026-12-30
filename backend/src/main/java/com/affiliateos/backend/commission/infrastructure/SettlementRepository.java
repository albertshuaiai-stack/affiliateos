package com.affiliateos.backend.commission.infrastructure;

import com.affiliateos.backend.commission.domain.*;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SettlementRepository extends JpaRepository<Settlement, UUID> {

    Optional<Settlement> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    List<Settlement> findAllByWorkspaceIdOrderByPeriodStartDesc(UUID workspaceId);
}
