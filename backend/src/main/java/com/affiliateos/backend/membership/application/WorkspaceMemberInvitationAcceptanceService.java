package com.affiliateos.backend.membership.application;

import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.domain.Role;
import com.affiliateos.backend.authorization.infrastructure.RoleRepository;
import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.application.InvalidWorkspaceMemberInvitationException.Reason;
import com.affiliateos.backend.membership.application.WorkspaceInvitationInvariantException.InvariantReason;
import com.affiliateos.backend.membership.domain.MembershipStatus;
import com.affiliateos.backend.membership.domain.WorkspaceMemberInvitation;
import com.affiliateos.backend.membership.domain.WorkspaceMemberInvitationStatus;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMemberInvitationRepository;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.membership.web.WorkspaceMembershipResponse;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.domain.WorkspaceStatus;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
public class WorkspaceMemberInvitationAcceptanceService {

    private static final String MEMBER_ROLE_CODE = "MEMBER";
    private static final String ACCEPTED_ACTION =
            "WORKSPACE_MEMBER_INVITATION_ACCEPTED";
    private static final String INVITATION_RESOURCE =
            "WORKSPACE_MEMBER_INVITATION";

    private final WorkspaceRepository workspaceRepository;
    private final UserAccountRepository userAccountRepository;
    private final WorkspaceMembershipRepository membershipRepository;
    private final WorkspaceMemberInvitationRepository invitationRepository;
    private final RoleRepository roleRepository;
    private final InvitationTokenGenerator tokenGenerator;
    private final AuditLogService auditLogService;

    public WorkspaceMemberInvitationAcceptanceService(
            WorkspaceRepository workspaceRepository,
            UserAccountRepository userAccountRepository,
            WorkspaceMembershipRepository membershipRepository,
            WorkspaceMemberInvitationRepository invitationRepository,
            RoleRepository roleRepository,
            InvitationTokenGenerator tokenGenerator,
            AuditLogService auditLogService
    ) {
        this.workspaceRepository = workspaceRepository;
        this.userAccountRepository = userAccountRepository;
        this.membershipRepository = membershipRepository;
        this.invitationRepository = invitationRepository;
        this.roleRepository = roleRepository;
        this.tokenGenerator = tokenGenerator;
        this.auditLogService = auditLogService;
    }

    @Transactional
    public WorkspaceMembershipResponse acceptInvitation(
            UUID workspaceId,
            UUID currentUserId,
            String rawToken
    ) {
        Objects.requireNonNull(workspaceId, "Workspace ID cannot be null.");
        Objects.requireNonNull(currentUserId, "Current user ID cannot be null.");

        if (rawToken == null || rawToken.isBlank()) {
            throw new InvalidWorkspaceMemberInvitationException(
                    Reason.TOKEN_NOT_FOUND
            );
        }

        String tokenHash = tokenGenerator.hashToken(rawToken);

        // Step 1: non-locking discovery. It only locates the invitation and
        // fails fast on an obvious mismatch; it is never the basis for
        // acceptance.
        WorkspaceMemberInvitation discoveredInvitation = invitationRepository
                .findByTokenHash(tokenHash)
                .orElseThrow(() -> new InvalidWorkspaceMemberInvitationException(
                        Reason.TOKEN_NOT_FOUND
                ));

        if (!currentUserId.equals(discoveredInvitation.getInvitedUser().getId())) {
            throw new InvalidWorkspaceMemberInvitationException(
                    Reason.WRONG_USER
            );
        }

        if (!workspaceId.equals(discoveredInvitation.getWorkspace().getId())) {
            throw new InvalidWorkspaceMemberInvitationException(
                    Reason.WRONG_WORKSPACE
            );
        }

        // Lock order:
        // Workspace -> Invited User -> Target Membership -> Invitation.
        Workspace workspace = workspaceRepository.findByIdForUpdate(workspaceId)
                .orElseThrow(() -> new InvalidWorkspaceMemberInvitationException(
                        Reason.WORKSPACE_UNAVAILABLE
                ));

        if (workspace.getStatus() != WorkspaceStatus.ACTIVE) {
            throw new InvalidWorkspaceMemberInvitationException(
                    Reason.WORKSPACE_UNAVAILABLE
            );
        }

        UserAccount invitedUser = userAccountRepository
                .findByIdForUpdate(currentUserId)
                .orElseThrow(() -> new InvalidWorkspaceMemberInvitationException(
                        Reason.USER_UNAVAILABLE
                ));

        if (!invitedUser.isActive()) {
            throw new InvalidWorkspaceMemberInvitationException(
                    Reason.USER_UNAVAILABLE
            );
        }

        WorkspaceMembership membership = membershipRepository
                .findByWorkspaceAndUserForUpdate(workspaceId, invitedUser.getId())
                .orElse(null);

        // Step 5: reload and lock the invitation, then re-validate it. The
        // discovery result above must not be trusted for status, expiry, or
        // ownership.
        WorkspaceMemberInvitation invitation = invitationRepository
                .findByTokenHashForUpdate(tokenHash)
                .orElseThrow(() -> new InvalidWorkspaceMemberInvitationException(
                        Reason.TOKEN_NOT_FOUND
                ));

        Instant now = Instant.now();

        if (!tokenHash.equals(invitation.getTokenHash())) {
            throw new InvalidWorkspaceMemberInvitationException(
                    Reason.TOKEN_NOT_FOUND
            );
        }

        if (!workspaceId.equals(invitation.getWorkspace().getId())) {
            throw new InvalidWorkspaceMemberInvitationException(
                    Reason.WRONG_WORKSPACE
            );
        }

        if (!invitedUser.getId().equals(invitation.getInvitedUser().getId())) {
            throw new InvalidWorkspaceMemberInvitationException(
                    Reason.WRONG_USER
            );
        }

        if (invitation.getStatus() == WorkspaceMemberInvitationStatus.REVOKED) {
            throw new InvalidWorkspaceMemberInvitationException(
                    Reason.REVOKED
            );
        }

        if (invitation.getStatus() == WorkspaceMemberInvitationStatus.ACCEPTED) {
            throw new InvalidWorkspaceMemberInvitationException(
                    Reason.ALREADY_ACCEPTED
            );
        }

        if (!invitation.isUsableAt(now)) {
            throw new InvalidWorkspaceMemberInvitationException(
                    Reason.EXPIRED
            );
        }

        if (membership == null
                || membership.getStatus() != MembershipStatus.INVITED) {
            throw new InvalidWorkspaceMemberInvitationException(
                    Reason.MEMBERSHIP_NOT_INVITED
            );
        }

        // Accepting must grant only the default MEMBER role. An INVITED
        // membership with pre-existing roles is an inconsistent state that
        // must not be carried over into ACTIVE.
        if (!membership.getRoles().isEmpty()) {
            throw new WorkspaceInvitationInvariantException(
                    InvariantReason.INVITED_MEMBERSHIP_HAS_ROLES
            );
        }

        Role memberRole = roleRepository.findByCode(MEMBER_ROLE_CODE)
                .orElseThrow(() -> new WorkspaceInvitationInvariantException(
                        InvariantReason.DEFAULT_MEMBER_ROLE_MISSING
                ));

        // Membership must become ACTIVE before the MEMBER role can be assigned.
        membership.acceptInvitation(now);
        membership.assignRole(memberRole);
        invitation.accept(now);

        // Same transaction: an audit failure propagates and rolls back the
        // membership and invitation changes above.
        auditLogService.recordSuccess(
                currentUserId,
                workspaceId,
                ACCEPTED_ACTION,
                INVITATION_RESOURCE,
                invitation.getId().toString(),
                Map.of("invitedUserId", invitedUser.getId().toString())
        );

        return WorkspaceMembershipResponse.from(membership);
    }
}
