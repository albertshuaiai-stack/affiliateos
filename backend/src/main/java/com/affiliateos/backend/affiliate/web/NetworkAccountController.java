package com.affiliateos.backend.affiliate.web;

import com.affiliateos.backend.affiliate.application.CredentialStatusView;
import com.affiliateos.backend.affiliate.application.NetworkAccountManagementService;
import com.affiliateos.backend.affiliate.application.NetworkAccountQueryService;
import com.affiliateos.backend.affiliate.application.NetworkAccountView;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;

import jakarta.validation.Valid;

import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/network-accounts")
public class NetworkAccountController {

    private final NetworkAccountQueryService queryService;
    private final NetworkAccountManagementService managementService;
    private final com.affiliateos.backend.affiliate.application.NetworkAccountCredentialService credentialService;

    public NetworkAccountController(
            NetworkAccountQueryService queryService,
            NetworkAccountManagementService managementService,
            com.affiliateos.backend.affiliate.application.NetworkAccountCredentialService credentialService
    ) {
        this.queryService = queryService;
        this.managementService = managementService;
        this.credentialService = credentialService;
    }

    @PostMapping
    public ResponseEntity<NetworkAccountResponse> createAccount(
            @PathVariable UUID workspaceId,
            @Valid @RequestBody CreateNetworkAccountRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId = resolveUserId(jwt);
        NetworkAccountView view = managementService.createAccount(
                workspaceId,
                actorUserId,
                request.networkId(),
                request.label(),
                request.externalAccountId()
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(NetworkAccountResponse.from(view));
    }

    @GetMapping
    public ResponseEntity<NetworkAccountPageResponse> listAccounts(
            @PathVariable UUID workspaceId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) UUID networkId,
            @RequestParam(required = false) String status,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId = resolveUserId(jwt);
        Page<NetworkAccountView> accounts =
                queryService.listAccounts(workspaceId, actorUserId, page, size, networkId, status);
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(NetworkAccountPageResponse.from(accounts));
    }

    @GetMapping("/{accountId}")
    public ResponseEntity<NetworkAccountResponse> getAccount(
            @PathVariable UUID workspaceId,
            @PathVariable UUID accountId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId = resolveUserId(jwt);
        NetworkAccountView view = queryService.getAccount(workspaceId, actorUserId, accountId);
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(NetworkAccountResponse.from(view));
    }

    @PutMapping("/{accountId}")
    public ResponseEntity<NetworkAccountResponse> updateAccount(
            @PathVariable UUID workspaceId,
            @PathVariable UUID accountId,
            @Valid @RequestBody UpdateNetworkAccountRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId = resolveUserId(jwt);
        NetworkAccountView view = managementService.updateAccount(
                workspaceId,
                actorUserId,
                accountId,
                request.label(),
                request.externalAccountId(),
                request.status()
        );
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(NetworkAccountResponse.from(view));
    }

    @PutMapping("/{accountId}/credentials")
    public ResponseEntity<CredentialStatusResponse> putCredentials(
            @PathVariable UUID workspaceId,
            @PathVariable UUID accountId,
            @Valid @RequestBody PutNetworkAccountCredentialsRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId = resolveUserId(jwt);
        CredentialStatusView view = credentialService.putCredentials(
                workspaceId,
                actorUserId,
                accountId,
                request.credentials()
        );
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(CredentialStatusResponse.from(view));
    }

    @DeleteMapping("/{accountId}/credentials")
    public ResponseEntity<Void> deleteCredentials(
            @PathVariable UUID workspaceId,
            @PathVariable UUID accountId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId = resolveUserId(jwt);
        credentialService.deleteCredentials(workspaceId, actorUserId, accountId);
        return ResponseEntity.noContent()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .build();
    }

    private static UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
