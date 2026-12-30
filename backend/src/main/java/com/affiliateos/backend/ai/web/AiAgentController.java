package com.affiliateos.backend.ai.web;

import com.affiliateos.backend.ai.application.AgentManagementService;
import com.affiliateos.backend.ai.application.AgentQueryService;
import com.affiliateos.backend.ai.application.AiViews;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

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

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 4.8 control plane: agents, versions, prompts and the tool directory (design §4.1). */
@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}")
public class AiAgentController {

    private final AgentManagementService managementService;
    private final AgentQueryService queryService;

    public AiAgentController(AgentManagementService managementService, AgentQueryService queryService) {
        this.managementService = managementService;
        this.queryService = queryService;
    }

    // ----------------------------------------------------------------- agents

    @PostMapping("/agents")
    public ResponseEntity<AgentResponse> createAgent(
            @PathVariable UUID workspaceId,
            @Valid @RequestBody CreateAgentRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        AiViews.AgentSummary summary = managementService.createAgent(
                workspaceId, resolveUserId(jwt), request.code(), request.name(), request.description());
        return noStore(HttpStatus.CREATED, AgentResponse.from(summary));
    }

    @GetMapping("/agents")
    public ResponseEntity<AiPageResponse<AgentResponse>> listAgents(
            @PathVariable UUID workspaceId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String status,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Page<AgentResponse> agents = queryService
                .listAgents(workspaceId, resolveUserId(jwt), page, size, status)
                .map(AgentResponse::from);
        return noStore(HttpStatus.OK, AiPageResponse.from(agents));
    }

    @GetMapping("/agents/{agentId}")
    public ResponseEntity<AgentDetailResponse> getAgent(
            @PathVariable UUID workspaceId,
            @PathVariable UUID agentId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return noStore(HttpStatus.OK, AgentDetailResponse.from(
                queryService.getAgent(workspaceId, resolveUserId(jwt), agentId)));
    }

    @PutMapping("/agents/{agentId}")
    public ResponseEntity<AgentResponse> updateAgent(
            @PathVariable UUID workspaceId,
            @PathVariable UUID agentId,
            @Valid @RequestBody UpdateAgentRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        AiViews.AgentSummary summary = managementService.updateAgent(
                workspaceId, resolveUserId(jwt), agentId, request.name(), request.description());
        return noStore(HttpStatus.OK, AgentResponse.from(summary));
    }

    @PostMapping("/agents/{agentId}/archive")
    public ResponseEntity<AgentResponse> archiveAgent(
            @PathVariable UUID workspaceId,
            @PathVariable UUID agentId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        AiViews.AgentSummary summary = managementService.archiveAgent(
                workspaceId, resolveUserId(jwt), agentId);
        return noStore(HttpStatus.OK, AgentResponse.from(summary));
    }

    // --------------------------------------------------------------- versions

    @PostMapping("/agents/{agentId}/versions")
    public ResponseEntity<VersionDetailResponse> createVersion(
            @PathVariable UUID workspaceId,
            @PathVariable UUID agentId,
            @Valid @RequestBody CreateVersionRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        AiViews.VersionDetail detail = managementService.createVersion(
                workspaceId, resolveUserId(jwt), agentId, request.promptVersionId(), request.model(),
                request.modelParams(), request.inputSchema(), request.outputSchema(), request.timeoutSeconds(),
                request.maxTokens(), request.maxCost(), request.toolCodes());
        return noStore(HttpStatus.CREATED, VersionDetailResponse.from(detail));
    }

    @PostMapping("/agents/{agentId}/versions/{version}/publish")
    public ResponseEntity<VersionDetailResponse> publishVersion(
            @PathVariable UUID workspaceId,
            @PathVariable UUID agentId,
            @PathVariable int version,
            @AuthenticationPrincipal Jwt jwt
    ) {
        AiViews.VersionDetail detail = managementService.publishVersion(
                workspaceId, resolveUserId(jwt), agentId, version);
        return noStore(HttpStatus.OK, VersionDetailResponse.from(detail));
    }

    @GetMapping("/agents/{agentId}/versions/{version}")
    public ResponseEntity<VersionDetailResponse> getVersion(
            @PathVariable UUID workspaceId,
            @PathVariable UUID agentId,
            @PathVariable int version,
            @AuthenticationPrincipal Jwt jwt
    ) {
        AiViews.VersionDetail detail = queryService.getVersion(workspaceId, resolveUserId(jwt), agentId, version);
        return noStore(HttpStatus.OK, VersionDetailResponse.from(detail));
    }

    @PostMapping("/agents/{agentId}/versions/{version}/archive")
    public ResponseEntity<VersionDetailResponse> archiveVersion(
            @PathVariable UUID workspaceId,
            @PathVariable UUID agentId,
            @PathVariable int version,
            @AuthenticationPrincipal Jwt jwt
    ) {
        AiViews.VersionDetail detail = managementService.archiveVersion(
                workspaceId, resolveUserId(jwt), agentId, version);
        return noStore(HttpStatus.OK, VersionDetailResponse.from(detail));
    }

    // ----------------------------------------------------------------- prompts

    @PostMapping("/prompts")
    public ResponseEntity<PromptDetailResponse> createPrompt(
            @PathVariable UUID workspaceId,
            @Valid @RequestBody CreatePromptRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        AiViews.PromptDetail detail = managementService.createPrompt(
                workspaceId, resolveUserId(jwt), request.code(), request.name(), request.content(),
                request.variables());
        return noStore(HttpStatus.CREATED, PromptDetailResponse.from(detail));
    }

    @GetMapping("/prompts")
    public ResponseEntity<AiPageResponse<PromptResponse>> listPrompts(
            @PathVariable UUID workspaceId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String code,
            @RequestParam(required = false) String status,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Page<PromptResponse> prompts = queryService
                .listPrompts(workspaceId, resolveUserId(jwt), page, size, code, status)
                .map(PromptResponse::from);
        return noStore(HttpStatus.OK, AiPageResponse.from(prompts));
    }

    @GetMapping("/prompts/{promptVersionId}")
    public ResponseEntity<PromptDetailResponse> getPrompt(
            @PathVariable UUID workspaceId,
            @PathVariable UUID promptVersionId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return noStore(HttpStatus.OK, PromptDetailResponse.from(
                queryService.getPrompt(workspaceId, resolveUserId(jwt), promptVersionId)));
    }

    @PostMapping("/prompts/{promptVersionId}/publish")
    public ResponseEntity<PromptDetailResponse> publishPrompt(
            @PathVariable UUID workspaceId,
            @PathVariable UUID promptVersionId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return noStore(HttpStatus.OK, PromptDetailResponse.from(
                managementService.publishPrompt(workspaceId, resolveUserId(jwt), promptVersionId)));
    }

    // ------------------------------------------------------------------- tools

    @GetMapping("/agent-tools")
    public ResponseEntity<AiPageResponse<ToolResponse>> listTools(
            @PathVariable UUID workspaceId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String status,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Page<ToolResponse> tools = queryService
                .listTools(workspaceId, resolveUserId(jwt), page, size, status)
                .map(ToolResponse::from);
        return noStore(HttpStatus.OK, AiPageResponse.from(tools));
    }

    // -------------------------------------------------------------- internals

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

    // -------------------------------------------------------------------- DTOs

    public record CreateAgentRequest(
            @NotBlank @Size(max = 64) String code,
            @NotBlank @Size(max = 160) String name,
            @Size(max = 2000) String description
    ) {
    }

    public record UpdateAgentRequest(
            @Size(max = 160) String name,
            @Size(max = 2000) String description
    ) {
    }

    public record AgentResponse(
            UUID id,
            String code,
            String name,
            String description,
            String status,
            Integer currentPublishedVersion,
            UUID createdBy,
            Instant createdAt,
            Instant updatedAt
    ) {
        static AgentResponse from(AiViews.AgentSummary view) {
            return new AgentResponse(view.id(), view.code(), view.name(), view.description(), view.status(),
                    view.currentPublishedVersion(), view.createdBy(), view.createdAt(), view.updatedAt());
        }
    }

    public record VersionResponse(
            UUID id,
            UUID agentId,
            int version,
            String status,
            UUID promptVersionId,
            String model,
            int timeoutSeconds,
            Long maxTokens,
            BigDecimal maxCost,
            Instant publishedAt,
            Instant createdAt
    ) {
        static VersionResponse from(AiViews.VersionSummary view) {
            return new VersionResponse(view.id(), view.agentId(), view.version(), view.status(),
                    view.promptVersionId(), view.model(), view.timeoutSeconds(), view.maxTokens(), view.maxCost(),
                    view.publishedAt(), view.createdAt());
        }
    }

    public record AgentDetailResponse(AgentResponse agent, List<VersionResponse> versions) {
        static AgentDetailResponse from(AiViews.AgentDetail view) {
            return new AgentDetailResponse(AgentResponse.from(view.agent()),
                    view.versions().stream().map(VersionResponse::from).toList());
        }
    }

    public record CreateVersionRequest(
            UUID promptVersionId,
            @NotBlank @Size(max = 80) String model,
            Map<String, Object> modelParams,
            Map<String, Object> inputSchema,
            Map<String, Object> outputSchema,
            Integer timeoutSeconds,
            Long maxTokens,
            BigDecimal maxCost,
            List<String> toolCodes
    ) {
    }

    public record VersionDetailResponse(
            VersionResponse version,
            Map<String, Object> modelParams,
            Map<String, Object> inputSchema,
            Map<String, Object> outputSchema,
            List<String> toolCodes,
            UUID publishedBy
    ) {
        static VersionDetailResponse from(AiViews.VersionDetail view) {
            return new VersionDetailResponse(VersionResponse.from(view.version()), view.modelParams(),
                    view.inputSchema(), view.outputSchema(), view.toolCodes(), view.publishedBy());
        }
    }

    public record CreatePromptRequest(
            @NotBlank @Size(max = 80) String code,
            @Size(max = 160) String name,
            @NotBlank @Size(max = 65536) String content,
            List<Map<String, Object>> variables
    ) {
    }

    public record PromptResponse(
            UUID id,
            UUID workspaceId,
            String code,
            int version,
            String name,
            List<Map<String, Object>> variables,
            String contentHash,
            String status,
            Instant createdAt,
            Instant publishedAt
    ) {
        static PromptResponse from(AiViews.PromptView view) {
            return new PromptResponse(view.id(), view.workspaceId(), view.code(), view.version(), view.name(),
                    view.variables(), view.contentHash(), view.status(), view.createdAt(), view.publishedAt());
        }
    }

    public record PromptDetailResponse(
            PromptResponse prompt,
            String content,
            UUID createdBy,
            UUID publishedBy
    ) {
        static PromptDetailResponse from(AiViews.PromptDetail view) {
            return new PromptDetailResponse(PromptResponse.from(view.prompt()), view.content(),
                    view.createdBy(), view.publishedBy());
        }
    }

    public record ToolResponse(
            UUID id,
            String code,
            String name,
            String description,
            String riskLevel,
            String sideEffect,
            boolean requiresApproval,
            String status
    ) {
        static ToolResponse from(AiViews.ToolView view) {
            return new ToolResponse(view.id(), view.code(), view.name(), view.description(), view.riskLevel(),
                    view.sideEffect(), view.requiresApproval(), view.status());
        }
    }
}
