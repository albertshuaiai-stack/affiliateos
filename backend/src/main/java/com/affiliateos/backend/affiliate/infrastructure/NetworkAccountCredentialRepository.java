package com.affiliateos.backend.affiliate.infrastructure;

import com.affiliateos.backend.affiliate.domain.NetworkAccountCredential;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Scoped repository for the credential extension table (P1-1, option A).
 *
 * The table has no workspace_id column; tenancy is inherited through
 * account_id -> network_accounts.workspace_id. Every method therefore joins
 * or filters by workspaceId, and callers must also lock/fetch the account by
 * (workspaceId, accountId) before touching credentials.
 */
public interface NetworkAccountCredentialRepository
        extends Repository<NetworkAccountCredential, UUID> {

    @Query("""
            SELECT c FROM NetworkAccountCredential c
            WHERE c.accountId = :accountId
              AND EXISTS (
                  SELECT 1 FROM NetworkAccount a
                  WHERE a.id = c.accountId AND a.workspaceId = :workspaceId
              )
            """)
    Optional<NetworkAccountCredential> findByAccountIdAndWorkspaceId(
            @Param("accountId") UUID accountId,
            @Param("workspaceId") UUID workspaceId
    );

    @Query("""
            SELECT CASE WHEN COUNT(c) > 0 THEN true ELSE false END
            FROM NetworkAccountCredential c
            WHERE c.accountId = :accountId
              AND EXISTS (
                  SELECT 1 FROM NetworkAccount a
                  WHERE a.id = c.accountId AND a.workspaceId = :workspaceId
              )
            """)
    boolean existsByAccountIdAndWorkspaceId(
            @Param("accountId") UUID accountId,
            @Param("workspaceId") UUID workspaceId
    );

    @Query("""
            SELECT c.accountId FROM NetworkAccountCredential c
            WHERE c.accountId IN :accountIds
              AND EXISTS (
                  SELECT 1 FROM NetworkAccount a
                  WHERE a.id = c.accountId AND a.workspaceId = :workspaceId
              )
            """)
    Set<UUID> findExistingAccountIds(
            @Param("accountIds") Collection<UUID> accountIds,
            @Param("workspaceId") UUID workspaceId
    );

    NetworkAccountCredential save(NetworkAccountCredential credential);

    NetworkAccountCredential saveAndFlush(NetworkAccountCredential credential);

    void delete(NetworkAccountCredential credential);

    void flush();
}
