package com.affiliateos.backend.affiliate.infrastructure;

import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.domain.NetworkAccountStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface NetworkAccountRepository extends JpaRepository<NetworkAccount, UUID> {

    Optional<NetworkAccount> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM NetworkAccount a WHERE a.id = :id AND a.workspaceId = :workspaceId")
    Optional<NetworkAccount> findByIdAndWorkspaceIdForUpdate(
            @Param("id") UUID id,
            @Param("workspaceId") UUID workspaceId
    );

    Page<NetworkAccount> findAllByWorkspaceId(UUID workspaceId, Pageable pageable);

    Page<NetworkAccount> findAllByWorkspaceIdAndStatus(
            UUID workspaceId,
            NetworkAccountStatus status,
            Pageable pageable
    );

    Page<NetworkAccount> findAllByWorkspaceIdAndNetworkId(
            UUID workspaceId,
            UUID networkId,
            Pageable pageable
    );

    Page<NetworkAccount> findAllByWorkspaceIdAndNetworkIdAndStatus(
            UUID workspaceId,
            UUID networkId,
            NetworkAccountStatus status,
            Pageable pageable
    );

    boolean existsByWorkspaceIdAndNetworkIdAndLabel(UUID workspaceId, UUID networkId, String label);

    boolean existsByWorkspaceIdAndNetworkIdAndExternalAccountId(
            UUID workspaceId,
            UUID networkId,
            String externalAccountId
    );
}
