package com.affiliateos.backend.tracking.infrastructure;

import com.affiliateos.backend.tracking.domain.Conversion;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * Scoped-only repository (no unscoped findById/findAll/deleteById). The platform
 * idempotency lookup is always bounded by the network account (which itself
 * belongs to one workspace).
 */
public interface ConversionRepository extends Repository<Conversion, UUID>, JpaSpecificationExecutor<Conversion> {

    Conversion save(Conversion conversion);

    Conversion saveAndFlush(Conversion conversion);

    Optional<Conversion> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Conversion c where c.id = :id and c.workspaceId = :workspaceId")
    Optional<Conversion> findByIdAndWorkspaceIdForUpdate(UUID id, UUID workspaceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Conversion c where c.workspaceId = :workspaceId "
            + "and c.networkAccountId = :networkAccountId and c.externalConversionId = :externalConversionId")
    Optional<Conversion> findForUpdateByAccountAndExternalId(
            UUID workspaceId, UUID networkAccountId, String externalConversionId);

    Optional<Conversion> findByWorkspaceIdAndNetworkAccountIdAndExternalConversionId(
            UUID workspaceId, UUID networkAccountId, String externalConversionId);

    Optional<Conversion> findByNetworkAccountIdAndExternalConversionId(
            UUID networkAccountId, String externalConversionId);

    boolean existsByNetworkAccountIdAndExternalConversionId(UUID networkAccountId, String externalConversionId);
}
