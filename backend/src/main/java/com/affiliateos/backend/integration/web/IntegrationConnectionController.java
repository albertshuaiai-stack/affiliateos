package com.affiliateos.backend.integration.web;

import com.affiliateos.backend.integration.application.ConnectionTestResult;
import com.affiliateos.backend.integration.application.CredentialView;
import com.affiliateos.backend.integration.application.IntegrationConnectionManagementService;
import com.affiliateos.backend.integration.application.IntegrationConnectionQueryService;
import com.affiliateos.backend.integration.application.IntegrationConnectionView;
import com.affiliateos.backend.integration.application.IntegrationCredentialService;
import com.affiliateos.backend.integration.application.IntegrationSyncService;
import com.affiliateos.backend.integration.application.InvalidIntegrationRequestException;
import com.affiliateos.backend.integration.domain.ConnectionStatus;
import com.affiliateos.backend.integration.domain.IntegrationSyncRun;
import com.affiliateos.backend.integration.domain.SyncRunSourceModule;
import com.affiliateos.backend.integration.domain.SyncRunStatus;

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

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.UUID;

/**
 * 4.11 Integration Hub management API (Phase 1): connections, credential
 * vault (write-only), connection tests and manual sync runs. Every response
 * (success and error) is no-store; credential payloads/ciphertexts are never
 * returned. OAuth and inbound webhook endpoints are NOT enabled in Phase 1.
 */
@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}")
public class IntegrationConnectionController {

    private final IntegrationConnectionQueryService queryService;
    private final IntegrationConnectionManagementService managementService;
    private final IntegrationCredentialService credentialService;
    private final IntegrationSyncService syncService;

    public IntegrationConnectionController(
            IntegrationConnectionQueryService queryService,
            IntegrationConnectionManagementService managementService,
            IntegrationCredentialService credentialService,
            IntegrationSyncService syncService
    ) {
        this.queryService = queryService;
        this.managementService = managementService;
        this.credentialService = credentialService;
        this.syncService = syncService;
    }

    @GetMapping("/integrations")
    public ResponseEntity<IntegrationPagedResponse<IntegrationConnectionResponse>> listConnections(
            @PathVariable UUID workspaceId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String providerCode,
            @RequestParam(required = false) String kind,
            @RequestParam(required = false) String status,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = IntegrationProviderController.resolveUserId(jwt);
        Page<IntegrationConnectionView> connections = queryService.listConnections(
                userId,
                workspaceId,
                page,
                size,
                providerCode,
                kind,
                parseConnectionStatus(status)
        );
        return noStore(ResponseEntity.ok(), IntegrationPagedResponse.from(
                connections,
                IntegrationConnectionResponse::from
        ));
    }

    @PostMapping("/integrations")
    public ResponseEntity<IntegrationConnectionResponse> createConnection(
            @PathVariable UUID workspaceId,
            @Valid @RequestBody CreateIntegrationConnectionRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = IntegrationProviderController.resolveUserId(jwt);
        IntegrationConnectionView view = managementService.createConnection(
                userId,
                workspaceId,
                request.providerCode(),
                request.name(),
                request.externalAccountId(),
                request.config()
        );
        return noStore(
                ResponseEntity.status(HttpStatus.CREATED),
                IntegrationConnectionResponse.from(view)
        );
    }

    @GetMapping("/integrations/{connectionId}")
    public ResponseEntity<IntegrationConnectionResponse> getConnection(
            @PathVariable UUID workspaceId,
            @PathVariable UUID connectionId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = IntegrationProviderController.resolveUserId(jwt);
        return noStore(
                ResponseEntity.ok(),
                IntegrationConnectionResponse.from(
                        queryService.getConnection(userId, workspaceId, connectionId)
                )
        );
    }

    @PutMapping("/integrations/{connectionId}")
    public ResponseEntity<IntegrationConnectionResponse> updateConnection(
            @PathVariable UUID workspaceId,
            @PathVariable UUID connectionId,
            @Valid @RequestBody UpdateIntegrationConnectionRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = IntegrationProviderController.resolveUserId(jwt);
        IntegrationConnectionView view = managementService.updateConnection(
                userId,
                workspaceId,
                connectionId,
                request.name(),
                request.externalAccountId(),
                request.config(),
                request.status()
        );
        return noStore(
                ResponseEntity.ok(),
                IntegrationConnectionResponse.from(view)
        );
    }

    @PostMapping("/integrations/{connectionId}/test")
    public ResponseEntity<ConnectionTestResponse> testConnection(
            @PathVariable UUID workspaceId,
            @PathVariable UUID connectionId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = IntegrationProviderController.resolveUserId(jwt);
        ConnectionTestResult result = managementService.testConnection(
                userId,
                workspaceId,
                connectionId
        );
        return noStore(ResponseEntity.ok(), ConnectionTestResponse.from(result));
    }

    @PutMapping("/integrations/{connectionId}/credentials/{credentialKind}")
    public ResponseEntity<CredentialResponse> putCredential(
            @PathVariable UUID workspaceId,
            @PathVariable UUID connectionId,
            @PathVariable String credentialKind,
            @Valid @RequestBody PutIntegrationCredentialRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = IntegrationProviderController.resolveUserId(jwt);
        CredentialView view = credentialService.putCredential(
                userId,
                workspaceId,
                connectionId,
                credentialKind,
                request.payload()
        );
        return noStore(ResponseEntity.ok(), CredentialResponse.from(view));
    }

    @DeleteMapping("/integrations/{connectionId}/credentials/{credentialKind}")
    public ResponseEntity<Void> deleteCredential(
            @PathVariable UUID workspaceId,
            @PathVariable UUID connectionId,
            @PathVariable String credentialKind,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = IntegrationProviderController.resolveUserId(jwt);
        credentialService.deleteCredential(
                userId,
                workspaceId,
                connectionId,
                credentialKind
        );
        return ResponseEntity.noContent()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .build();
    }

    @PostMapping("/integrations/{connectionId}/sync")
    public ResponseEntity<SyncRunAcceptedResponse> triggerSync(
            @PathVariable UUID workspaceId,
            @PathVariable UUID connectionId,
            @RequestBody(required = false) TriggerIntegrationSyncRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = IntegrationProviderController.resolveUserId(jwt);
        Instant windowStart = request == null ? null : request.windowStart();
        Instant windowEnd = request == null ? null : request.windowEnd();
        IntegrationSyncRun run = syncService.triggerManualSync(
                userId,
                workspaceId,
                connectionId,
                windowStart,
                windowEnd
        );
        return noStore(
                ResponseEntity.status(HttpStatus.ACCEPTED),
                SyncRunAcceptedResponse.from(run)
        );
    }

    @GetMapping("/integrations/{connectionId}/sync-runs")
    public ResponseEntity<IntegrationPagedResponse<SyncRunResponse>> listConnectionSyncRuns(
            @PathVariable UUID workspaceId,
            @PathVariable UUID connectionId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String status,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = IntegrationProviderController.resolveUserId(jwt);
        Page<IntegrationSyncRun> runs = syncService.listConnectionSyncRuns(
                userId,
                workspaceId,
                connectionId,
                page,
                size,
                parseSyncRunStatus(status)
        );
        return noStore(
                ResponseEntity.ok(),
                IntegrationPagedResponse.from(runs, SyncRunResponse::from)
        );
    }

    @GetMapping("/sync-runs")
    public ResponseEntity<IntegrationPagedResponse<SyncRunResponse>> listWorkspaceSyncRuns(
            @PathVariable UUID workspaceId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String providerCode,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String sourceModule,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = IntegrationProviderController.resolveUserId(jwt);
        Page<IntegrationSyncRun> runs = syncService.listWorkspaceSyncRuns(
                userId,
                workspaceId,
                page,
                size,
                providerCode,
                parseSyncRunStatus(status),
                parseSourceModule(sourceModule),
                parseDayStart(from),
                parseDayEndExclusive(to)
        );
        return noStore(
                ResponseEntity.ok(),
                IntegrationPagedResponse.from(runs, SyncRunResponse::from)
        );
    }

    @GetMapping("/sync-runs/{syncRunId}")
    public ResponseEntity<SyncRunResponse> getSyncRun(
            @PathVariable UUID workspaceId,
            @PathVariable UUID syncRunId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = IntegrationProviderController.resolveUserId(jwt);
        return noStore(
                ResponseEntity.ok(),
                SyncRunResponse.from(
                        syncService.getSyncRun(userId, workspaceId, syncRunId)
                )
        );
    }

    private static ConnectionStatus parseConnectionStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return ConnectionStatus.valueOf(raw.trim());
        } catch (IllegalArgumentException exception) {
            throw new InvalidIntegrationRequestException(
                    "status must be one of ACTIVE, DISABLED, ERROR."
            );
        }
    }

    private static SyncRunStatus parseSyncRunStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return SyncRunStatus.valueOf(raw.trim());
        } catch (IllegalArgumentException exception) {
            throw new InvalidIntegrationRequestException(
                    "status is not a valid sync run status."
            );
        }
    }

    private static SyncRunSourceModule parseSourceModule(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return SyncRunSourceModule.valueOf(raw.trim());
        } catch (IllegalArgumentException exception) {
            throw new InvalidIntegrationRequestException(
                    "sourceModule must be INTEGRATION or AFFILIATE."
            );
        }
    }

    private static Instant parseDayStart(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return parseDay(raw).atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    private static Instant parseDayEndExclusive(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return parseDay(raw).plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    private static LocalDate parseDay(String raw) {
        try {
            return LocalDate.parse(raw.trim());
        } catch (DateTimeParseException exception) {
            throw new InvalidIntegrationRequestException(
                    "Date filters must use YYYY-MM-DD (UTC day)."
            );
        }
    }

    private static <T> ResponseEntity<T> noStore(
            ResponseEntity.BodyBuilder builder,
            T body
    ) {
        return builder
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(body);
    }
}
