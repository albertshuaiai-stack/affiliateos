package com.affiliateos.backend.affiliate.infrastructure;

import com.affiliateos.backend.affiliate.domain.Offer;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OfferRepository extends JpaRepository<Offer, UUID>, JpaSpecificationExecutor<Offer> {

    Optional<Offer> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM Offer o WHERE o.id = :id AND o.workspaceId = :workspaceId")
    Optional<Offer> findByIdAndWorkspaceIdForUpdate(
            @Param("id") UUID id,
            @Param("workspaceId") UUID workspaceId
    );

    Page<Offer> findAllByWorkspaceId(UUID workspaceId, Pageable pageable);

    List<Offer> findAllByWorkspaceIdAndProgramId(UUID workspaceId, UUID programId);

    boolean existsByWorkspaceIdAndProgramIdAndExternalOfferId(
            UUID workspaceId,
            UUID programId,
            String externalOfferId
    );
}
