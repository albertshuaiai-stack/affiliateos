package com.affiliateos.backend.membership.web;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.membership.application.WorkspaceMemberInvitationAcceptanceService;
import com.affiliateos.backend.membership.application.WorkspaceMemberInvitationService;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/members/invitations")
public class WorkspaceMemberInvitationController {

    private final WorkspaceMemberInvitationService invitationService;
    private final WorkspaceMemberInvitationAcceptanceService acceptanceService;

    public WorkspaceMemberInvitationController(
            WorkspaceMemberInvitationService invitationService,
            WorkspaceMemberInvitationAcceptanceService acceptanceService
    ) {
        this.invitationService = invitationService;
        this.acceptanceService = acceptanceService;
    }

    @PostMapping
    public ResponseEntity<WorkspaceMemberInvitationCreatedResponse> createInvitation(
            @PathVariable UUID workspaceId,
            @Valid @RequestBody CreateWorkspaceMemberInvitationRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID requesterId = resolveUserId(jwt);

        WorkspaceMemberInvitationCreatedResponse response =
                invitationService.createInvitation(
                        workspaceId,
                        request.email(),
                        requesterId
                );

        return ResponseEntity.status(HttpStatus.CREATED)
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(response);
    }

    @PostMapping("/accept")
    public ResponseEntity<WorkspaceMembershipResponse> acceptInvitation(
            @PathVariable UUID workspaceId,
            @Valid @RequestBody AcceptWorkspaceMemberInvitationRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID requesterId = resolveUserId(jwt);

        WorkspaceMembershipResponse response =
                acceptanceService.acceptInvitation(
                        workspaceId,
                        requesterId,
                        request.token()
                );

        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(response);
    }

    private UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
