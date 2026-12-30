package com.affiliateos.backend.audit.web;

import com.affiliateos.backend.audit.application.AuditLogQueryService;
import com.affiliateos.backend.audit.application.InvalidAuditQueryException;
import com.affiliateos.backend.audit.domain.AuditLog;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;

import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.UUID;

/**
 * Audit query API (4.12.1): {@code audit:read} only (OWNER/ADMIN). All
 * responses are no-store; the workspace comes from the path and the actor from
 * the JWT subject only.
 */
@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/audit-logs")
public class AuditLogController {

    private final AuditLogQueryService queryService;

    public AuditLogController(AuditLogQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping
    public ResponseEntity<AuditLogPageResponse> listAuditLogs(
            @PathVariable UUID workspaceId,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String actorUserId,
            @RequestParam(required = false) String resourceType,
            @RequestParam(required = false) String resourceId,
            @RequestParam(required = false) String outcome,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = resolveUserId(jwt);
        Page<AuditLog> logs = queryService.listAuditLogs(
                userId,
                workspaceId,
                new AuditLogQueryService.AuditLogFilter(
                        action,
                        parseUuid(actorUserId, "actorUserId"),
                        resourceType,
                        resourceId,
                        outcome,
                        parseInstant(from, "from"),
                        parseInstant(to, "to")
                ),
                page,
                size
        );
        return noStore(ResponseEntity.ok(), AuditLogPageResponse.from(logs));
    }

    @GetMapping("/{auditLogId}")
    public ResponseEntity<AuditLogResponse> getAuditLog(
            @PathVariable UUID workspaceId,
            @PathVariable UUID auditLogId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = resolveUserId(jwt);
        return noStore(
                ResponseEntity.ok(),
                AuditLogResponse.from(
                        queryService.getAuditLog(userId, workspaceId, auditLogId)
                )
        );
    }

    private static UUID parseUuid(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException exception) {
            throw new InvalidAuditQueryException(
                    field + " must be a valid UUID."
            );
        }
    }

    private static Instant parseInstant(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(raw.trim());
        } catch (DateTimeParseException exception) {
            throw new InvalidAuditQueryException(
                    field + " must be an ISO-8601 instant."
            );
        }
    }

    private static UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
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
