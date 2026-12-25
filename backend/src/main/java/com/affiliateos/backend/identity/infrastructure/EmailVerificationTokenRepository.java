package com.affiliateos.backend.identity.infrastructure;

import com.affiliateos.backend.identity.domain.EmailVerificationToken;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface EmailVerificationTokenRepository
        extends JpaRepository<EmailVerificationToken, UUID> {

    /*
     * Initial non-locking lookup.
     *
     * Use this only to discover the user ID.
     * The caller must lock the user first, then reload the token
     * with findByTokenHashForUpdate().
     */
    @Query("""
            SELECT t
            FROM EmailVerificationToken t
            WHERE t.tokenHash = :tokenHash
            """)
    Optional<EmailVerificationToken> findByTokenHash(
            @Param("tokenHash") String tokenHash
    );

    /*
     * Must be called after the owning UserAccount row is locked.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT t
            FROM EmailVerificationToken t
            WHERE t.tokenHash = :tokenHash
            """)
    Optional<EmailVerificationToken> findByTokenHashForUpdate(
            @Param("tokenHash") String tokenHash
    );

    /*
     * Caller must already hold a PESSIMISTIC_WRITE lock on the user.
     *
     * Expired but otherwise outstanding tokens are also revoked.
     * This is necessary because the partial unique index does not
     * exclude tokens merely because their expires_at has passed.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE EmailVerificationToken t
            SET t.revokedAt = :revokedAt
            WHERE t.user.id = :userId
              AND t.consumedAt IS NULL
              AND t.revokedAt IS NULL
            """)
    int revokeOutstandingTokens(
            @Param("userId") UUID userId,
            @Param("revokedAt") Instant revokedAt
    );
}
