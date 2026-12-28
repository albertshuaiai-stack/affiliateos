package com.affiliateos.backend.authorization.infrastructure;

import com.affiliateos.backend.membership.domain.WorkspaceMembership;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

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
}
