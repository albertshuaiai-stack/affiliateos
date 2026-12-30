package com.affiliateos.backend.tracking.infrastructure;

import com.affiliateos.backend.tracking.domain.NetworkAccountWebhook;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.Optional;
import java.util.UUID;

/**
 * Webhook token is looked up by its SHA-256 hash globally (the hash is a secret
 * bearer capability and is unique); account-scoped management calls pass both
 * workspace and account.
 */
public interface NetworkAccountWebhookRepository extends Repository<NetworkAccountWebhook, UUID> {

    NetworkAccountWebhook save(NetworkAccountWebhook webhook);

    NetworkAccountWebhook saveAndFlush(NetworkAccountWebhook webhook);

    Optional<NetworkAccountWebhook> findByTokenHash(String tokenHash);

    Optional<NetworkAccountWebhook> findByAccountIdAndWorkspaceId(UUID accountId, UUID workspaceId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from NetworkAccountWebhook w where w.accountId = :accountId and w.workspaceId = :workspaceId")
    Optional<NetworkAccountWebhook> findByAccountIdAndWorkspaceIdForUpdate(UUID accountId, UUID workspaceId);

    boolean existsByAccountIdAndWorkspaceId(UUID accountId, UUID workspaceId);
}
