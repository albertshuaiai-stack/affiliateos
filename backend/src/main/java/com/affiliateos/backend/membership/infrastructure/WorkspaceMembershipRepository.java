package com.affiliateos.backend.membership.infrastructure;

import com.affiliateos.backend.membership.domain.MembershipStatus;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WorkspaceMembershipRepository
        extends JpaRepository<WorkspaceMembership, UUID> {

    Page<WorkspaceMembership> findAllByWorkspace_Id(
            UUID workspaceId,
            Pageable pageable
    );

    Page<WorkspaceMembership> findAllByWorkspace_IdAndStatusNot(
            UUID workspaceId,
            MembershipStatus status,
            Pageable pageable
    );

    /*
     * Counts ACTIVE memberships holding the OWNER role regardless of the
     * owning user's status. Do NOT use this for last-owner protection; use
     * countEffectiveActiveOwnersByWorkspaceId instead.
     */
    @Query("""
            SELECT COUNT(DISTINCT m.id)
            FROM WorkspaceMembership m
            JOIN m.roles r
            WHERE m.workspace.id = :workspaceId
              AND m.status = com.affiliateos.backend.membership.domain.MembershipStatus.ACTIVE
              AND r.code = 'OWNER'
            """)
    long countActiveOwnersByWorkspaceId(
            @Param("workspaceId") UUID workspaceId
    );

    /*
     * Effective owners are owners that can actually act: membership ACTIVE,
     * OWNER role, and user ACTIVE.
     * Read-only (no row locks): last-owner protection relies on the caller
     * holding the Workspace lock, which all owner-changing paths must take
     * first. Do not use this query for authorization decisions.
     */
    @Query("""
            SELECT COUNT(DISTINCT m.id)
            FROM WorkspaceMembership m
            JOIN m.roles r
            JOIN m.user u
            WHERE m.workspace.id = :workspaceId
              AND m.status = com.affiliateos.backend.membership.domain.MembershipStatus.ACTIVE
              AND r.code = 'OWNER'
              AND u.status = com.affiliateos.backend.identity.domain.UserStatus.ACTIVE
            """)
    long countEffectiveActiveOwnersByWorkspaceId(
            @Param("workspaceId") UUID workspaceId
    );

    Optional<WorkspaceMembership> findByWorkspace_IdAndUser_Id(
            UUID workspaceId,
            UUID userId
    );

    /*
     * Caller must already hold Workspace and User locks.
     * This method acquires the Membership lock in the agreed lock order.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT m
            FROM WorkspaceMembership m
            WHERE m.workspace.id = :workspaceId
              AND m.user.id = :userId
            """)
    Optional<WorkspaceMembership> findByWorkspaceAndUserForUpdate(
            @Param("workspaceId") UUID workspaceId,
            @Param("userId") UUID userId
    );

    boolean existsByWorkspace_IdAndUser_Id(
            UUID workspaceId,
            UUID userId
    );

    List<WorkspaceMembership> findAllByUser_Id(UUID userId);
}
