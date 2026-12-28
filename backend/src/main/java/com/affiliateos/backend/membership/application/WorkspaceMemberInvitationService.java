package com.affiliateos.backend.membership.application;

import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
import com.affiliateos.backend.membership.application.WorkspaceInvitationInvariantException.InvariantReason;
import com.affiliateos.backend.membership.application.WorkspaceMemberInvitationNotAvailableException.Reason;
import com.affiliateos.backend.membership.domain.MembershipStatus;
import com.affiliateos.backend.membership.domain.WorkspaceMemberInvitation;
import com.affiliateos.backend.membership.domain.WorkspaceMemberInvitationStatus;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMemberInvitationRepository;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.membership.web.WorkspaceMemberInvitationCreatedResponse;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.domain.WorkspaceStatus;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
public class WorkspaceMemberInvitationService {

    private static final Duration INVITATION_TTL = Duration.ofDays(7);
    private static final String MEMBERS_INVITE = "members:invite";

    private final WorkspaceRepository workspaceRepository;
    private final UserAccountRepository userAccountRepository;
    private final WorkspaceMembershipRepository membershipRepository;
    private final WorkspaceMemberInvitationRepository invitationRepository;
    private final InvitationTokenGenerator tokenGenerator;
    private final AuditLogService auditLogService;
    private final WorkspaceAuthorizationService authorizationService;
    private final Clock clock;

    public WorkspaceMemberInvitationService(
            WorkspaceRepository workspaceRepository,
            UserAccountRepository userAccountRepository,
            WorkspaceMembershipRepository membershipRepository,
            WorkspaceMemberInvitationRepository invitationRepository,
            InvitationTokenGenerator tokenGenerator,
            AuditLogService auditLogService,
            WorkspaceAuthorizationService authorizationService,
            Clock clock
    ) {
        this.workspaceRepository = workspaceRepository;
        this.userAccountRepository = userAccountRepository;
        this.membershipRepository = membershipRepository;
        this.invitationRepository = invitationRepository;
        this.tokenGenerator = tokenGenerator;
        this.auditLogService = auditLogService;
        this.authorizationService = authorizationService;
        this.clock = clock;
    }

    @Transactional
    public WorkspaceMemberInvitationCreatedResponse createInvitation(
            UUID workspaceId,
            String email,
            UUID invitedByUserId
    ) {
        Objects.requireNonNull(workspaceId, "Workspace ID cannot be null.");
        Objects.requireNonNull(invitedByUserId, "Inviter user ID cannot be null.");

        String normalizedEmail = normalizeEmail(email);

        // Lock order:
        // Workspace -> Actor Membership -> Invited User -> Target Membership -> Invitation.
        Workspace workspace = workspaceRepository.findByIdForUpdate(workspaceId)
                .orElseThrow(() -> new WorkspaceMemberInvitationNotAvailableException(
                        Reason.WORKSPACE_NOT_FOUND
                ));

        // Locks the inviter's membership row and verifies members:invite on it.
        authorizationService.requirePermissionForUpdate(
                invitedByUserId,
                workspaceId,
                MEMBERS_INVITE
        );

        if (workspace.getStatus() != WorkspaceStatus.ACTIVE) {
            throw new WorkspaceMemberInvitationNotAvailableException(
                    Reason.WORKSPACE_NOT_ACTIVE
            );
        }

        var invitedUser = userAccountRepository.findByEmailForUpdate(normalizedEmail)
                .orElseThrow(() -> new WorkspaceMemberInvitationNotAvailableException(
                        Reason.INVITED_USER_NOT_FOUND
                ));

        if (!invitedUser.isActive()) {
            throw new WorkspaceMemberInvitationNotAvailableException(
                    Reason.INVITED_USER_NOT_ACTIVE
            );
        }

        WorkspaceMembership membership = membershipRepository
                .findByWorkspaceAndUserForUpdate(workspaceId, invitedUser.getId())
                .orElse(null);

        if (membership != null) {
            if (membership.getStatus() == MembershipStatus.REMOVED) {
                membership.rejoin();
                membership.markInvitedAfterRejoin();
            } else if (membership.getStatus() != MembershipStatus.INVITED) {
                throw new WorkspaceMemberInvitationNotAvailableException(
                        Reason.TARGET_MEMBERSHIP_NOT_ELIGIBLE
                );
            }
        } else {
            membership = WorkspaceMembership.invited(workspace, invitedUser);
            membershipRepository.save(membership);
        }

        // An INVITED membership must not carry roles. Never clear roles
        // silently here; surface the inconsistent state instead.
        if (!membership.getRoles().isEmpty()) {
            throw new WorkspaceInvitationInvariantException(
                    InvariantReason.INVITED_MEMBERSHIP_HAS_ROLES
            );
        }

        Instant now = clock.instant();

        WorkspaceMemberInvitation existingPending = invitationRepository
                .findByWorkspaceAndUserAndStatusForUpdate(
                        workspaceId,
                        invitedUser.getId(),
                        WorkspaceMemberInvitationStatus.PENDING
                )
                .orElse(null);

        if (existingPending != null) {
            if (existingPending.isUsableAt(now)) {
                throw new WorkspaceMemberInvitationAlreadyPendingException();
            }

            existingPending.revoke(now);

            // Flush the revocation before the replacement invitation is
            // inserted. V10's partial unique index allows only one PENDING
            // invitation per workspace and user, and Hibernate would otherwise
            // run the new INSERT before this UPDATE at commit time.
            invitationRepository.flush();
        }

        String rawToken = tokenGenerator.generateToken();
        Instant expiresAt = now.plus(INVITATION_TTL);

        WorkspaceMemberInvitation invitation = new WorkspaceMemberInvitation(
                workspace,
                invitedUser,
                userAccountRepository.getReferenceById(invitedByUserId),
                tokenGenerator.hashToken(rawToken),
                now,
                expiresAt
        );

        invitation = invitationRepository.save(invitation);

        UUID invitationId = invitation.getId();
        if (invitationId == null) {
            throw new WorkspaceInvitationInvariantException(
                    InvariantReason.INVITATION_ID_NOT_GENERATED
            );
        }

        auditLogService.recordSuccess(
                invitedByUserId,
                workspaceId,
                "WORKSPACE_MEMBER_INVITED",
                "WORKSPACE_MEMBER_INVITATION",
                invitationId.toString(),
                Map.of("invitedUserId", invitedUser.getId().toString())
        );

        return new WorkspaceMemberInvitationCreatedResponse(
                invitationId,
                rawToken,
                expiresAt,
                invitation.getStatus().name()
        );
    }

    private String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Email cannot be blank.");
        }

        return email.trim().toLowerCase(Locale.ROOT);
    }
}
