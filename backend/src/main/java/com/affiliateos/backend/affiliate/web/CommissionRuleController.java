package com.affiliateos.backend.affiliate.web;

import com.affiliateos.backend.affiliate.application.CommissionRuleCommand;
import com.affiliateos.backend.affiliate.application.CommissionRuleManagementService;
import com.affiliateos.backend.affiliate.application.CommissionRuleQueryService;
import com.affiliateos.backend.affiliate.application.CommissionRuleView;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;

import jakarta.validation.Valid;

import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}")
public class CommissionRuleController {

    private final CommissionRuleQueryService queryService;
    private final CommissionRuleManagementService managementService;

    public CommissionRuleController(
            CommissionRuleQueryService queryService,
            CommissionRuleManagementService managementService
    ) {
        this.queryService = queryService;
        this.managementService = managementService;
    }

    @PostMapping("/offers/{offerId}/commission-rules")
    public ResponseEntity<CommissionRuleResponse> createRule(
            @PathVariable UUID workspaceId,
            @PathVariable UUID offerId,
            @Valid @RequestBody UpsertCommissionRuleRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId = resolveUserId(jwt);
        CommissionRuleView view = managementService.createRule(
                workspaceId, actorUserId, offerId, toCommand(request));
        return ResponseEntity.status(HttpStatus.CREATED)
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(CommissionRuleResponse.from(view));
    }

    @GetMapping("/offers/{offerId}/commission-rules")
    public ResponseEntity<CommissionRulePageResponse> listRules(
            @PathVariable UUID workspaceId,
            @PathVariable UUID offerId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "false") boolean includeArchived,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId = resolveUserId(jwt);
        Page<CommissionRuleView> rules = queryService.listRules(
                workspaceId, actorUserId, offerId, page, size, includeArchived);
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(CommissionRulePageResponse.from(rules));
    }

    @GetMapping("/commission-rules/{ruleId}")
    public ResponseEntity<CommissionRuleResponse> getRule(
            @PathVariable UUID workspaceId,
            @PathVariable UUID ruleId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId = resolveUserId(jwt);
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(CommissionRuleResponse.from(queryService.getRule(workspaceId, actorUserId, ruleId)));
    }

    @PutMapping("/commission-rules/{ruleId}")
    public ResponseEntity<CommissionRuleResponse> updateRule(
            @PathVariable UUID workspaceId,
            @PathVariable UUID ruleId,
            @Valid @RequestBody UpsertCommissionRuleRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId = resolveUserId(jwt);
        CommissionRuleView view = managementService.updateRule(
                workspaceId, actorUserId, ruleId, toCommand(request));
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(CommissionRuleResponse.from(view));
    }

    @PostMapping("/commission-rules/{ruleId}/archive")
    public ResponseEntity<Void> archiveRule(
            @PathVariable UUID workspaceId,
            @PathVariable UUID ruleId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID actorUserId = resolveUserId(jwt);
        managementService.archiveRule(workspaceId, actorUserId, ruleId);
        return ResponseEntity.noContent()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .build();
    }

    private static CommissionRuleCommand toCommand(UpsertCommissionRuleRequest request) {
        List<CommissionRuleCommand.TierInput> tiers = request.tiers() == null
                ? null
                : request.tiers().stream()
                        .map(tier -> tier == null
                                ? null
                                : new CommissionRuleCommand.TierInput(
                                        tier.tierOrder(),
                                        tier.fromAmount(),
                                        tier.toAmount(),
                                        tier.rate()))
                        .toList();
        return new CommissionRuleCommand(
                request.ruleType(),
                request.rate(),
                request.currency(),
                request.effectiveFrom(),
                request.effectiveTo(),
                tiers
        );
    }

    private static UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
