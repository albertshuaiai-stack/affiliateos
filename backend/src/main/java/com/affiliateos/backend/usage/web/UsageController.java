package com.affiliateos.backend.usage.web;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.usage.application.UsageQueryService;
import com.affiliateos.backend.usage.application.UsageValidationException;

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
 * Workspace usage report API (4.12.5 Phase 1): {@code usage:read} only
 * (OWNER/ADMIN). No-store; the workspace comes from the path and the actor
 * from the JWT subject only.
 */
@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/usage")
public class UsageController {

    private final UsageQueryService queryService;

    public UsageController(UsageQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping
    public ResponseEntity<UsageReportResponse> getUsage(
            @PathVariable UUID workspaceId,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) String metric,
            @RequestParam(required = false) String granularity,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = resolveUserId(jwt);
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(UsageReportResponse.from(
                        queryService.getUsage(
                                userId,
                                workspaceId,
                                parseInstant(from, "from"),
                                parseInstant(to, "to"),
                                metric,
                                granularity
                        )
                ));
    }

    private static Instant parseInstant(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(raw.trim());
        } catch (DateTimeParseException exception) {
            throw new UsageValidationException(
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
}
