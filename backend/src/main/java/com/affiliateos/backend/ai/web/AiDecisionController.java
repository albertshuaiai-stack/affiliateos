package com.affiliateos.backend.ai.web;

import com.affiliateos.backend.ai.application.AiDecisionService;
import com.affiliateos.backend.ai.application.AiViews;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;

import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

/**
 * 4.8.7 Decision domain control plane (global AI decision model §5.1).
 * Every endpoint requires ai:approve (OWNER/ADMIN); ai:read does NOT grant
 * Decision access. Phase B exposes read, business-history events and
 * record-level accept/reject only - there is no execute/cancel/evaluate
 * endpoint yet (Phase C / 4.8.7 execution service). All responses no-store.
 */
@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}")
public class AiDecisionController {

    private final AiDecisionService decisionService;

    public AiDecisionController(AiDecisionService decisionService) {
        this.decisionService = decisionService;
    }

    public record DecisionNoteRequest(String note) {
    }

    @GetMapping("/ai-decisions")
    public ResponseEntity<AiPageResponse<AiViews.DecisionSummary>> listDecisions(
            @PathVariable UUID workspaceId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) UUID agentId,
            @RequestParam(required = false) String operationClass,
            @RequestParam(required = false) String riskLevel,
            @RequestParam(required = false) String actionType,
            @RequestParam(required = false) String targetResourceType,
            @RequestParam(required = false) Instant createdFrom,
            @RequestParam(required = false) Instant createdTo,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Page<AiViews.DecisionSummary> decisions = decisionService.listDecisions(
                workspaceId, resolveUserId(jwt), page, size, status, agentId, operationClass, riskLevel,
                actionType, targetResourceType, createdFrom, createdTo);
        return noStore(AiPageResponse.from(decisions));
    }

    @GetMapping("/ai-decisions/{decisionId}")
    public ResponseEntity<AiViews.DecisionDetail> getDecision(
            @PathVariable UUID workspaceId,
            @PathVariable UUID decisionId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return noStore(decisionService.getDecision(workspaceId, resolveUserId(jwt), decisionId));
    }

    @GetMapping("/ai-decisions/{decisionId}/events")
    public ResponseEntity<AiPageResponse<AiViews.DecisionEventView>> listDecisionEvents(
            @PathVariable UUID workspaceId,
            @PathVariable UUID decisionId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Page<AiViews.DecisionEventView> events = decisionService
                .listEvents(workspaceId, resolveUserId(jwt), decisionId, page, size);
        return noStore(AiPageResponse.from(events));
    }

    @PostMapping("/ai-decisions/{decisionId}/accept")
    public ResponseEntity<AiViews.DecisionDetail> acceptDecision(
            @PathVariable UUID workspaceId,
            @PathVariable UUID decisionId,
            @RequestBody(required = false) DecisionNoteRequest body,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return noStore(decisionService.accept(
                workspaceId, resolveUserId(jwt), decisionId, body == null ? null : body.note()));
    }

    @PostMapping("/ai-decisions/{decisionId}/reject")
    public ResponseEntity<AiViews.DecisionDetail> rejectDecision(
            @PathVariable UUID workspaceId,
            @PathVariable UUID decisionId,
            @RequestBody(required = false) DecisionNoteRequest body,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return noStore(decisionService.reject(
                workspaceId, resolveUserId(jwt), decisionId, body == null ? null : body.note()));
    }

    // -------------------------------------------------------------- internals

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.status(HttpStatus.OK)
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(body);
    }

    private static UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
