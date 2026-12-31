package com.affiliateos.backend.ai.web;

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

import java.util.Map;
import java.util.UUID;

/**
 * 4.8.4 machine interface (HMAC service identity, no JWT; only registered when
 * affiliateos.ai.internal.enabled=true; /internal/v1/** is blocked at nginx in
 * production). The request runs as the service, not as a user: every tool call
 * is executed as the task requester inside the run's workspace.
 */
@RestController
@RequestMapping("/internal/v1")
@ConditionalOnProperty(prefix = "affiliateos.ai.internal", name = "enabled", havingValue = "true")
public class AiInternalController {

    private final ToolGatewayService gateway;

    public AiInternalController(ToolGatewayService gateway) {
        this.gateway = gateway;
    }

    public record ToolCallBody(String callId, String toolCode, Map<String, Object> arguments, String approvalId) {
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
