package com.affiliateos.backend.membership.application;

import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.membership.domain.WorkspaceMemberInvitation;
import com.affiliateos.backend.membership.domain.WorkspaceMemberInvitationStatus;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMemberInvitationRepository;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
public class WorkspaceMemberInvitationRevocationService {

    private static final String MEMBERS_INVITE = "members:invite";
    private static final String REVOKED_ACTION =
            "WORKSPACE_MEMBER_INVITATION_REVOKED";
    private static final String INVITATION_RESOURCE =
            "WORKSPACE_MEMBER_INVITATION";

    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceMemberInvitationRepository invitationRepository;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public WorkspaceMemberInvitationRevocationService(
            WorkspaceRepository workspaceRepository,
            WorkspaceMemberInvitationRepository invitationRepository,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService,
            Clock clock
    ) {
        this.workspaceRepository = workspaceRepository;
        this.invitationRepository = invitationRepository;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
        this.clock = clock;
    }

    @Transactional
    public void revokeInvitation(
            UUID workspaceId,
            UUID actorUserId,
            UUID invitationId
    ) {
        Objects.requireNonNull(workspaceId, "Workspace ID cannot be null.");
        Objects.requireNonNull(actorUserId, "Actor user ID cannot be null.");
        Objects.requireNonNull(invitationId, "Invitation ID cannot be null.");

        // Lock order: Workspace -> Actor Membership -> Invitation.
        workspaceRepository.findByIdForUpdate(workspaceId)
                .orElseThrow(WorkspaceMemberInvitationNotFoundException::new);

        // Locks the actor's membership row and verifies members:invite on it.
        authorizationService.requirePermissionForUpdate(
                actorUserId,
                workspaceId,
                MEMBERS_INVITE
        );

        WorkspaceMemberInvitation invitation = invitationRepository
                .findByIdForUpdate(invitationId, workspaceId)
                .orElseThrow(WorkspaceMemberInvitationNotFoundException::new);

        if (invitation.getStatus() != WorkspaceMemberInvitationStatus.PENDING) {
            throw new WorkspaceMemberInvitationNotPendingException();
        }

        Instant now = clock.instant();
        invitation.revoke(now);

        // The target membership stays INVITED; only the invitation is revoked.
        auditLogService.recordSuccess(
                actorUserId,
                workspaceId,
                REVOKED_ACTION,
                INVITATION_RESOURCE,
                invitationId.toString(),
                Map.of(
                        "invitedUserId",
                        invitation.getInvitedUser().getId().toString()
                )
        );
    }
}
