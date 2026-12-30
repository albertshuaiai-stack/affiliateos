package com.affiliateos.backend.campaign.web;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.campaign.application.TrafficSourceAccountManagementService;
import com.affiliateos.backend.campaign.application.TrafficSourceAccountManagementService.AccountWithToken;
import com.affiliateos.backend.campaign.application.TrafficSourceAccountView;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/traffic-source-accounts")
public class TrafficSourceAccountController {

    private final TrafficSourceAccountManagementService service;

    public TrafficSourceAccountController(TrafficSourceAccountManagementService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<TrafficSourceAccountResponse> createAccount(
            @PathVariable UUID workspaceId,
            @Valid @RequestBody CreateTrafficSourceAccountRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        AccountWithToken created = service.createAccount(
                workspaceId, resolveUserId(jwt), request.trafficSourceCode(), request.externalAccountId(),
                request.name(), request.currency(), request.timezone());
        return ResponseEntity.status(HttpStatus.CREATED)
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(TrafficSourceAccountResponse.from(created.account(), created.token()));
    }

    @GetMapping
    public ResponseEntity<List<TrafficSourceAccountResponse>> listAccounts(
            @PathVariable UUID workspaceId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        List<TrafficSourceAccountResponse> accounts = service.listAccounts(workspaceId, resolveUserId(jwt))
                .stream().map(view -> TrafficSourceAccountResponse.from(view, null)).toList();
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(accounts);
    }

    @PostMapping("/{accountId}/rotate-token")
    public ResponseEntity<TrafficSourceAccountResponse> rotateToken(
            @PathVariable UUID workspaceId,
            @PathVariable UUID accountId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        AccountWithToken rotated = service.rotateToken(workspaceId, resolveUserId(jwt), accountId);
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(TrafficSourceAccountResponse.from(rotated.account(), rotated.token()));
    }

    @PostMapping("/{accountId}/revoke")
    public ResponseEntity<TrafficSourceAccountResponse> revoke(
            @PathVariable UUID workspaceId,
            @PathVariable UUID accountId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        TrafficSourceAccountView view = service.revoke(workspaceId, resolveUserId(jwt), accountId);
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(TrafficSourceAccountResponse.from(view, null));
    }

    private static UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
