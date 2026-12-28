package com.affiliateos.backend.workspace.infrastructure;

import com.affiliateos.backend.workspace.domain.Workspace;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WorkspaceRepository extends JpaRepository<Workspace, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT w FROM Workspace w WHERE w.id = :workspaceId")
    Optional<Workspace> findByIdForUpdate(
            @Param("workspaceId") UUID workspaceId
    );

    Optional<Workspace> findBySlug(String slug);

    boolean existsBySlug(String slug);

    @Query("""
            SELECT DISTINCT w
            FROM com.affiliateos.backend.membership.domain.WorkspaceMembership m
            JOIN m.workspace w
            JOIN m.user u
            JOIN m.roles r
            JOIN r.permissions p
            WHERE u.id = :userId
              AND u.status = com.affiliateos.backend.identity.domain.UserStatus.ACTIVE
              AND m.status = com.affiliateos.backend.membership.domain.MembershipStatus.ACTIVE
              AND w.status = com.affiliateos.backend.workspace.domain.WorkspaceStatus.ACTIVE
              AND p.code = :permissionCode
            ORDER BY w.createdAt ASC, w.id ASC
            """)
    List<Workspace> findAccessibleWorkspaces(
            @Param("userId") UUID userId,
            @Param("permissionCode") String permissionCode
    );
}
