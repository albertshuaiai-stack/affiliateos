package com.affiliateos.backend.integration.infrastructure;

import com.affiliateos.backend.integration.domain.IntegrationConnection;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface IntegrationConnectionRepository
        extends JpaRepository<IntegrationConnection, UUID>,
        JpaSpecificationExecutor<IntegrationConnection> {

    Optional<IntegrationConnection> findByIdAndWorkspaceId(
            UUID connectionId,
            UUID workspaceId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT c
            FROM IntegrationConnection c
            WHERE c.id = :connectionId
              AND c.workspaceId = :workspaceId
            """)
    Optional<IntegrationConnection> findByIdAndWorkspaceIdForUpdate(
            @Param("connectionId") UUID connectionId,
            @Param("workspaceId") UUID workspaceId
    );

    boolean existsByWorkspaceIdAndProviderIdAndName(
            UUID workspaceId,
            UUID providerId,
            String name
    );

    boolean existsByWorkspaceIdAndProviderIdAndExternalAccountId(
            UUID workspaceId,
            UUID providerId,
            String externalAccountId
    );
}
