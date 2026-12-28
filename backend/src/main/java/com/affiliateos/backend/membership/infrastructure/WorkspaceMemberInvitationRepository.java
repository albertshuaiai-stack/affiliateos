package com.affiliateos.backend.membership.infrastructure;

import com.affiliateos.backend.membership.domain.WorkspaceMemberInvitation;
import com.affiliateos.backend.membership.domain.WorkspaceMemberInvitationStatus;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface WorkspaceMemberInvitationRepository
        extends JpaRepository<WorkspaceMemberInvitation, UUID> {

    /*
     * Initial non-locking lookup.
     * Use only to discover workspace and invited-user IDs.
     */
    @Query("""
            SELECT i
            FROM WorkspaceMemberInvitation i
            WHERE i.tokenHash = :tokenHash
            """)
    Optional<WorkspaceMemberInvitation> findByTokenHash(
            @Param("tokenHash") String tokenHash
    );

    /*
     * Call only after locking Workspace, User, and Membership.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT i
            FROM WorkspaceMemberInvitation i
            WHERE i.tokenHash = :tokenHash
            """)
    Optional<WorkspaceMemberInvitation> findByTokenHashForUpdate(
            @Param("tokenHash") String tokenHash
    );

    /*
     * Caller must already hold Workspace, User, and Membership locks.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT i
            FROM WorkspaceMemberInvitation i
            WHERE i.workspace.id = :workspaceId
              AND i.invitedUser.id = :userId
              AND i.status = :status
            """)
    Optional<WorkspaceMemberInvitation> findByWorkspaceAndUserAndStatusForUpdate(
            @Param("workspaceId") UUID workspaceId,
            @Param("userId") UUID userId,
            @Param("status") WorkspaceMemberInvitationStatus status
    );

    /*
     * Caller must already hold the Workspace lock.
     * The workspace id is part of the lookup so an invitation from another
     * workspace is never exposed or revocable through this workspace.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT i
            FROM WorkspaceMemberInvitation i
            WHERE i.id = :invitationId
              AND i.workspace.id = :workspaceId
            """)
    Optional<WorkspaceMemberInvitation> findByIdForUpdate(
            @Param("invitationId") UUID invitationId,
            @Param("workspaceId") UUID workspaceId
    );
}
