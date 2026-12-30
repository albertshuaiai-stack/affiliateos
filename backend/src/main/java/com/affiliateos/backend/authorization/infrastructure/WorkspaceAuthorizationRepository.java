package com.affiliateos.backend.authorization.infrastructure;

import com.affiliateos.backend.membership.domain.WorkspaceMembership;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WorkspaceAuthorizationRepository
        extends JpaRepository<WorkspaceMembership, UUID> {

    @Query("""
            SELECT CASE WHEN COUNT(m) > 0 THEN true ELSE false END
            FROM WorkspaceMembership m
            JOIN m.workspace w
            JOIN m.user u
            JOIN m.roles r
            JOIN r.permissions p
            WHERE w.id = :workspaceId
              AND w.status = com.affiliateos.backend.workspace.domain.WorkspaceStatus.ACTIVE
              AND u.id = :userId
              AND u.status = com.affiliateos.backend.identity.domain.UserStatus.ACTIVE
              AND m.status = com.affiliateos.backend.membership.domain.MembershipStatus.ACTIVE
              AND p.code = :permissionCode
            """)
    boolean existsActiveMembershipWithPermission(
            @Param("userId") UUID userId,
            @Param("workspaceId") UUID workspaceId,
            @Param("permissionCode") String permissionCode
    );

    /*
     * Read-only lookup for the G1 permission context: the membership of one
     * user in one workspace with its roles fetched. Workspace and user are
     * fetched so the caller can verify their ACTIVE state; callers never
     * treat a missing row differently from an inactive one.
     */
    @Query("""
            SELECT DISTINCT m
            FROM WorkspaceMembership m
            JOIN FETCH m.workspace w
            JOIN FETCH m.user u
            LEFT JOIN FETCH m.roles r
            WHERE w.id = :workspaceId
              AND u.id = :userId
            """)
    Optional<WorkspaceMembership> findMembershipWithRoles(
            @Param("workspaceId") UUID workspaceId,
            @Param("userId") UUID userId
    );

    @Query("""
            SELECT DISTINCT u.id
            FROM WorkspaceMembership m
            JOIN m.workspace w
            JOIN m.user u
            JOIN m.roles r
            JOIN r.permissions p
            WHERE w.id = :workspaceId
              AND w.status = com.affiliateos.backend.workspace.domain.WorkspaceStatus.ACTIVE
              AND u.status = com.affiliateos.backend.identity.domain.UserStatus.ACTIVE
              AND m.status = com.affiliateos.backend.membership.domain.MembershipStatus.ACTIVE
              AND p.code = :permissionCode
            ORDER BY u.id
            """)
    List<UUID> findActiveUserIdsWithPermission(
            @Param("workspaceId") UUID workspaceId,
            @Param("permissionCode") String permissionCode
    );

    /*
     * Locks the actor's membership row so a write flow can evaluate the
     * permission from a stable, locked membership state.
     * Caller must already hold the Workspace lock.
     * Lock order: Workspace -> Actor Membership.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT m
            FROM WorkspaceMembership m
            WHERE m.workspace.id = :workspaceId
              AND m.user.id = :userId
            """)
    Optional<WorkspaceMembership> findMembershipForUpdate(
            @Param("workspaceId") UUID workspaceId,
            @Param("userId") UUID userId
    );
}
