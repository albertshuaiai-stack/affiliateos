package com.affiliateos.backend.authorization.infrastructure;

import com.affiliateos.backend.membership.domain.WorkspaceMembership;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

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
