package com.affiliateos.backend.ai.web;

import com.affiliateos.backend.ai.application.AgentApprovalService;
import com.affiliateos.backend.ai.application.AiViews;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** 4.8 approvals: list/detail (ai:read) and approve/reject (ai:approve; 4.8 §4.1). */
@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}")
public class AiApprovalController {

    private final AgentApprovalService approvalService;

    public AiApprovalController(AgentApprovalService approvalService) {
        this.approvalService = approvalService;
    }

    @GetMapping("/agent-approvals")
    public ResponseEntity<AiPageResponse<ApprovalResponse>> listApprovals(
            @PathVariable UUID workspaceId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String status,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Page<ApprovalResponse> approvals = approvalService
                .listApprovals(workspaceId, resolveUserId(jwt), page, size, status)
                .map(ApprovalResponse::from);
        return noStore(HttpStatus.OK, AiPageResponse.from(approvals));
    }

    @GetMapping("/agent-approvals/{approvalId}")
    public ResponseEntity<ApprovalResponse> getApproval(
            @PathVariable UUID workspaceId,
            @PathVariable UUID approvalId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return noStore(HttpStatus.OK, ApprovalResponse.from(
                approvalService.getApproval(workspaceId, resolveUserId(jwt), approvalId)));
    }

    @PostMapping("/agent-approvals/{approvalId}/approve")
    public ResponseEntity<ApprovalResponse> approve(
            @PathVariable UUID workspaceId,
            @PathVariable UUID approvalId,
            @Valid @RequestBody(required = false) ApprovalDecisionRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        String comment = request == null ? null : request.comment();
        return noStore(HttpStatus.OK, ApprovalResponse.from(
                approvalService.approve(workspaceId, resolveUserId(jwt), approvalId, comment)));
    }

    @PostMapping("/agent-approvals/{approvalId}/reject")
    public ResponseEntity<ApprovalResponse> reject(
            @PathVariable UUID workspaceId,
            @PathVariable UUID approvalId,
            @Valid @RequestBody(required = false) ApprovalDecisionRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        String comment = request == null ? null : request.comment();
        return noStore(HttpStatus.OK, ApprovalResponse.from(
                approvalService.reject(workspaceId, resolveUserId(jwt), approvalId, comment)));
    }

    private static <T> ResponseEntity<T> noStore(HttpStatus status, T body) {
        return ResponseEntity.status(status)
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

    public record ApprovalDecisionRequest(@Size(max = 500) String comment) {
    }

    /** Approval view: raw payload is not exposed; approvalPreview is the redacted preview. */
    public record ApprovalResponse(
            UUID id,
            UUID decisionId,
            String actionRequestId,
            String actionType,
            String toolCode,
            String operationClass,
            UUID actorUserId,
            UUID requestedBy,
            String targetResourceType,
            UUID targetResourceId,
            Map<String, Object> targetScope,
            String payloadDigest,
            String payloadSchemaVersion,
            BigDecimal budgetImpactAmount,
            String budgetImpactCurrency,
            String budgetImpactPeriod,
            String policyVersion,
            String riskLevel,
            boolean requiresApproval,
            String status,
            UUID approverUserId,
            Instant decidedAt,
            String decisionComment,
            Instant expiresAt,
            Instant consumedAt,
            String consumedExecutionRef,
            Map<String, Object> approvalPreview,
            Instant createdAt,
            Instant updatedAt
    ) {
        static ApprovalResponse from(AiViews.ApprovalView view) {
            return new ApprovalResponse(view.id(), view.decisionId(), view.actionRequestId(), view.actionType(),
                    view.toolCode(), view.operationClass(), view.actorUserId(), view.requestedBy(),
                    view.targetResourceType(), view.targetResourceId(), view.targetScope(), view.payloadDigest(),
                    view.payloadSchemaVersion(), view.budgetImpactAmount(), view.budgetImpactCurrency(),
                    view.budgetImpactPeriod(), view.policyVersion(), view.riskLevel(), view.requiresApproval(),
                    view.status(), view.approverUserId(), view.decidedAt(), view.decisionComment(),
                    view.expiresAt(), view.consumedAt(), view.consumedExecutionRef(), view.approvalPreview(),
                    view.createdAt(), view.updatedAt());
        }
    }
}
