package com.affiliateos.backend.ai.web;

import com.affiliateos.backend.ai.application.AgentCallbackService;
import com.affiliateos.backend.ai.application.AiExceptions.AgentApprovalNotFoundException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentRunNotFoundException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentToolValidationException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentVersionNotFoundException;
import com.affiliateos.backend.ai.application.ToolGatewayService;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 4.8.4/4.8.5 machine interface (HMAC service identity, no JWT; only registered
 * when affiliateos.ai.internal.enabled=true; /internal/v1/** is blocked at nginx
 * in production). The request runs as the service, not as a user: every tool
 * call is executed as the task requester inside the run's workspace, and the
 * callback (4.8.5) only records run/steps/usage and terminal transitions.
 */
@RestController
@RequestMapping("/internal/v1")
@ConditionalOnProperty(prefix = "affiliateos.ai.internal", name = "enabled", havingValue = "true")
public class AiInternalController {

    private final ToolGatewayService gateway;
    private final AgentCallbackService callbackService;

    public AiInternalController(ToolGatewayService gateway, AgentCallbackService callbackService) {
        this.gateway = gateway;
        this.callbackService = callbackService;
    }

    public record ToolCallBody(String callId, String toolCode, Map<String, Object> arguments, String approvalId) {
    }

    public record UsageBody(
            String provider,
            String model,
            Integer promptTokens,
            Integer completionTokens,
            Integer totalTokens,
            Integer cachedInputTokens,
            Integer reasoningTokens,
            Integer latencyMs,
            String status,
            String errorCode
    ) {
    }

    public record StepBody(
            Integer stepIndex,
            String stepType,
            String status,
            String toolCode,
            String callId,
            String name,
            Integer durationMs,
            String errorCode
    ) {
    }

    public record ProposalBody(
            String actionType,
            Map<String, Object> target,
            Map<String, Object> params,
            Map<String, Object> budgetImpact,
            Map<String, Object> expectedImpact,
            Double confidence,
            String objective
    ) {
    }

    public record CallbackBody(
            String status,
            Map<String, Object> result,
            String errorCode,
            List<UsageBody> usage,
            List<StepBody> steps,
            List<ProposalBody> proposals
    ) {
    }

    @PostMapping("/agent-runs/{runId}/tool-calls")
    public ResponseEntity<Map<String, Object>> submitToolCall(
            @PathVariable String runId, @RequestBody(required = false) ToolCallBody body) {
        UUID parsedRunId = requireUuid(runId, "runId", AgentRunNotFoundException::new);
        ToolGatewayService.ToolCallRequest request = body == null ? null
                : new ToolGatewayService.ToolCallRequest(body.callId(), body.toolCode(), body.arguments(),
                parseOptionalUuid(body.approvalId(), "approvalId"));
        ToolGatewayService.ToolCallResponse response = gateway.submitToolCall(parsedRunId, request);
        return ResponseEntity.status(response.httpStatus()).body(response.body());
    }

    @GetMapping("/agent-runs/{runId}/tool-calls/{callId}")
    public Map<String, Object> getToolCall(@PathVariable String runId, @PathVariable String callId) {
        UUID parsedRunId = requireUuid(runId, "runId", AgentRunNotFoundException::new);
        return gateway.getToolCall(parsedRunId, callId);
    }

    @GetMapping("/agent-runs/{runId}/approvals/{approvalId}")
    public Map<String, Object> getApproval(@PathVariable String runId, @PathVariable String approvalId) {
        UUID parsedRunId = requireUuid(runId, "runId", AgentRunNotFoundException::new);
        UUID parsedApprovalId = requireUuid(approvalId, "approvalId", AgentApprovalNotFoundException::new);
        return gateway.getApproval(parsedRunId, parsedApprovalId);
    }

    @GetMapping("/agents/{agentVersionId}/runtime-spec")
    public Map<String, Object> runtimeSpec(@PathVariable String agentVersionId) {
        UUID parsedVersionId = requireUuid(agentVersionId, "agentVersionId", AgentVersionNotFoundException::new);
        return gateway.runtimeSpec(parsedVersionId);
    }

    /** 4.8.5 run callback: result, steps, usage, proposals (camelCase, same contract as Python CallbackPayload). */
    @PostMapping("/agent-runs/{runId}/callback")
    public Map<String, Object> callback(
            @PathVariable String runId, @RequestBody(required = false) CallbackBody body) {
        UUID parsedRunId = requireUuid(runId, "runId", AgentRunNotFoundException::new);
        AgentCallbackService.Command command = body == null ? null : new AgentCallbackService.Command(
                body.status(),
                body.result(),
                body.errorCode(),
                body.usage() == null ? null : body.usage().stream()
                        .map(item -> new AgentCallbackService.UsageItem(
                                item.provider(), item.model(), item.promptTokens(), item.completionTokens(),
                                item.totalTokens(), item.cachedInputTokens(), item.reasoningTokens(),
                                item.latencyMs(), item.status(), item.errorCode()))
                        .toList(),
                body.steps() == null ? null : body.steps().stream()
                        .map(item -> new AgentCallbackService.StepItem(
                                item.stepIndex(), item.stepType(), item.status(), item.toolCode(),
                                item.callId(), item.name(), item.durationMs(), item.errorCode()))
                        .toList(),
                body.proposals() == null ? null : body.proposals().stream()
                        .map(item -> new AgentCallbackService.ProposalItem(
                                item.actionType(), item.target(), item.params(), item.budgetImpact(),
                                item.expectedImpact(), item.confidence(), item.objective()))
                        .toList());
        return callbackService.handle(parsedRunId, command);
    }

    private UUID requireUuid(String value, String field, java.util.function.Supplier<RuntimeException> notFound) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException exception) {
            throw notFound.get();
        }
    }

    private UUID parseOptionalUuid(String value, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException exception) {
            throw new AgentToolValidationException(field + " is invalid.");
        }
    }
}
