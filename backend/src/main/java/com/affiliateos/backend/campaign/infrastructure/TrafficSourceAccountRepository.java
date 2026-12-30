package com.affiliateos.backend.campaign.infrastructure;

import com.affiliateos.backend.campaign.domain.TrafficSourceAccount;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TrafficSourceAccountRepository extends Repository<TrafficSourceAccount, UUID> {

    Optional<TrafficSourceAccount> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from TrafficSourceAccount a where a.id = :id and a.workspaceId = :workspaceId")
    Optional<TrafficSourceAccount> findByIdAndWorkspaceIdForUpdate(UUID id, UUID workspaceId);

    Optional<TrafficSourceAccount> findByPushTokenHash(String pushTokenHash);

    Optional<TrafficSourceAccount> findByWorkspaceIdAndTrafficSourceAndExternalAccountId(
            UUID workspaceId, String trafficSource, String externalAccountId);

    List<TrafficSourceAccount> findAllByWorkspaceIdOrderByCreatedAtAsc(UUID workspaceId);

    TrafficSourceAccount save(TrafficSourceAccount account);

    TrafficSourceAccount saveAndFlush(TrafficSourceAccount account);

    void flush();
}
