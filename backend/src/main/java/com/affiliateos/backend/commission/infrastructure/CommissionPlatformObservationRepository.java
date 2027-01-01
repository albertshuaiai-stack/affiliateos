package com.affiliateos.backend.commission.infrastructure;

import com.affiliateos.backend.commission.domain.*;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CommissionPlatformObservationRepository extends JpaRepository<CommissionPlatformObservation, UUID> {

    Optional<CommissionPlatformObservation> findByWorkspaceIdAndObservationFingerprint(UUID workspaceId, String observationFingerprint);

    List<CommissionPlatformObservation> findAllByWorkspaceIdOrderByCreatedAtAsc(UUID workspaceId);

    List<CommissionPlatformObservation> findAllByWorkspaceIdAndConversionIdOrderByCreatedAtAsc(UUID workspaceId, UUID conversionId);
}
