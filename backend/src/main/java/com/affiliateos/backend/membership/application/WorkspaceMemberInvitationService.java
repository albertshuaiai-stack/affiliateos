package com.affiliateos.backend.membership.application;

import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;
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

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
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

    public WorkspaceMemberInvitationService(
            WorkspaceRepository workspaceRepository,
            UserAccountRepository userAccountRepository,
            WorkspaceMembershipRepository membershipRepository,
            WorkspaceMemberInvitationRepository invitationRepository,
            InvitationTokenGenerator tokenGenerator,
            AuditLogService auditLogService,
            WorkspaceAuthorizationService authorizationService
    ) {
        this.workspaceRepository = workspaceRepository;
        this.userAccountRepository = userAccountRepository;
        this.membershipRepository = membershipRepository;
        this.invitationRepository = invitationRepository;
        this.tokenGenerator = tokenGenerator;
        this.auditLogService = auditLogService;
        this.authorizationService = authorizationService;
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
                .orElseThrow(() -> new NoSuchElementException("Workspace not found."));

        // Locks the inviter's membership row and verifies members:invite on it.
        authorizationService.requirePermissionForUpdate(
                invitedByUserId,
                workspaceId,
                MEMBERS_INVITE
        );

        if (workspace.getStatus() != WorkspaceStatus.ACTIVE) {
            throw new IllegalStateException("Workspace is not active.");
        }

        var invitedUser = userAccountRepository.findByEmailForUpdate(normalizedEmail)
                .orElseThrow(() -> new NoSuchElementException("User account not found."));

        if (!invitedUser.isActive()) {
            throw new IllegalStateException("User account is not active.");
        }

        WorkspaceMembership membership = membershipRepository
                .findByWorkspaceAndUserForUpdate(workspaceId, invitedUser.getId())
                .orElse(null);

        if (membership != null) {
            if (membership.getStatus() == MembershipStatus.REMOVED) {
                membership.rejoin();
                membership.markInvitedAfterRejoin();
            } else if (membership.getStatus() != MembershipStatus.INVITED) {
                throw new IllegalStateException(
                        "User already has a non-invited membership in this workspace."
                );
            }
        } else {
            membership = WorkspaceMembership.invited(workspace, invitedUser);
            membershipRepository.save(membership);
        }

        // An INVITED membership must not carry roles. Never clear roles
        // silently here; surface the inconsistent state instead.
        if (!membership.getRoles().isEmpty()) {
            throw new InconsistentWorkspaceMembershipException();
        }

        Instant now = Instant.now();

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
            throw new IllegalStateException("Invitation ID was not generated.");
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
                rawToken,
                expiresAt
        );
    }

    private String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Email cannot be blank.");
        }

        return email.trim().toLowerCase(Locale.ROOT);
    }
}
