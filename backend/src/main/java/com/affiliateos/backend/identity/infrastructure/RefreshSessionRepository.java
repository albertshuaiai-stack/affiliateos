package com.affiliateos.backend.identity.infrastructure;

import com.affiliateos.backend.identity.domain.RefreshSession;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface RefreshSessionRepository
        extends JpaRepository<RefreshSession, UUID> {

    @Query("""
            SELECT s.familyId
            FROM RefreshSession s
            WHERE s.tokenHash = :tokenHash
            """)
    Optional<UUID> findFamilyIdByTokenHash(
            @Param("tokenHash") String tokenHash
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT s
            FROM RefreshSession s
            WHERE s.familyId = :familyId
              AND s.parentSession IS NULL
            """)
    Optional<RefreshSession> findFamilyRootForUpdate(
            @Param("familyId") UUID familyId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT s
            FROM RefreshSession s
            WHERE s.tokenHash = :tokenHash
            """)
    Optional<RefreshSession> findByTokenHashForUpdate(
            @Param("tokenHash") String tokenHash
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE RefreshSession s
            SET s.revokedAt = :revokedAt
            WHERE s.familyId = :familyId
              AND s.revokedAt IS NULL
            """)
    int revokeFamily(
            @Param("familyId") UUID familyId,
            @Param("revokedAt") Instant revokedAt
    );
}
