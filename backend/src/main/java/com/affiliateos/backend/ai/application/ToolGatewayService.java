package com.affiliateos.backend.ai.application;

import com.affiliateos.backend.ai.application.AiExceptions.AgentApprovalNotAvailableException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentApprovalNotFoundException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentDataConflictException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentRunNotFoundException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentTaskNotFoundException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentToolExecutionException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentToolNotAllowedException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentToolNotFoundException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentToolNotImplementedException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentToolValidationException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentVersionNotFoundException;
import com.affiliateos.backend.ai.application.AiExceptions.InvalidAgentTaskStateException;
import com.affiliateos.backend.ai.domain.AgentApproval;
import com.affiliateos.backend.ai.domain.AgentRun;
import com.affiliateos.backend.ai.domain.AgentRunStep;
import com.affiliateos.backend.ai.domain.AgentTask;
import com.affiliateos.backend.ai.domain.AgentTool;
import com.affiliateos.backend.ai.domain.AgentVersion;
import com.affiliateos.backend.ai.domain.AgentVersionTool;
import com.affiliateos.backend.ai.domain.ApprovalDraft;
import com.affiliateos.backend.ai.domain.OperationClass;
import com.affiliateos.backend.ai.domain.PromptVersion;
import com.affiliateos.backend.ai.domain.RiskLevel;
import com.affiliateos.backend.ai.infrastructure.AgentApprovalRepository;
import com.affiliateos.backend.ai.infrastructure.AgentRunRepository;
import com.affiliateos.backend.ai.infrastructure.AgentRunStepRepository;
import com.affiliateos.backend.ai.infrastructure.AgentTaskRepository;
import com.affiliateos.backend.ai.infrastructure.AgentToolRepository;
import com.affiliateos.backend.ai.infrastructure.AgentVersionRepository;
import com.affiliateos.backend.ai.infrastructure.AgentVersionToolRepository;
import com.affiliateos.backend.ai.infrastructure.PromptVersionRepository;
import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 4.8.4 tool gateway: the only path from the Python runtime to Java tools.
 *
 * Five gates (design §4.1 / §6.1): (1) authenticated service call + run lookup,
 * (2) run/task active, (3) tool whitelisted for the run's agent version and
 * run-safe (HIGH/FINANCIAL tools are never callable from a Run - P0-05 B8),
 * (4) the task requester still holds ai:run and the handler's domain
 * permission, (5) arguments validated against the tool schema.
 *
 * Lock order: Workspace -> AgentTask -> AgentRun -> Step/Approval; the handler
 * executes OUTSIDE any transaction (its own transactions) and the result is
 * recorded in a second short transaction. Every mutating step re-reads state
 * after locking. Tool call idempotency: unique (run_id, call_id); repeated
 * calls return the stored outcome, a concurrent in-flight call returns 409.
 *
 * Approvals: a run-safe tool with requires_approval=true returns 202 with a
 * PENDING approval bound to payload_digest(toolCode, args, runId, callId);
 * the retry with the same callId + approvalId executes once after the approval
 * is APPROVED and not expired, atomically consuming it (CONSUMED). Rejected /
 * expired / mismatched approvals are 409.
 */
public class ToolGatewayService {

    private static final Logger log = LoggerFactory.getLogger(ToolGatewayService.class);
    private static final String RESOURCE_APPROVAL = "AGENT_APPROVAL";
    private static final String RESOURCE_RUN = "AGENT_RUN";
    private static final String TARGET_RUN = "AGENT_RUN";
    private static final int MAX_RESULT_STORED_BYTES = 64 * 1024;
    private static final int MAX_CALL_ID_LENGTH = 80;

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;
    private final AgentTaskRepository taskRepository;
    private final AgentRunRepository runRepository;
    private final AgentRunStepRepository stepRepository;
    private final AgentApprovalRepository approvalRepository;
    private final AgentToolRepository toolRepository;
    private final AgentVersionRepository versionRepository;
    private final AgentVersionToolRepository versionToolRepository;
    private final PromptVersionRepository promptVersionRepository;
    private final ToolHandlerRegistry handlerRegistry;
    private final AiInternalProperties properties;
    private final Clock clock;
    private final AiMetrics metrics;
    private final TransactionTemplate transactionTemplate;

    public ToolGatewayService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService,
            AgentTaskRepository taskRepository,
            AgentRunRepository runRepository,
            AgentRunStepRepository stepRepository,
            AgentApprovalRepository approvalRepository,
            AgentToolRepository toolRepository,
            AgentVersionRepository versionRepository,
            AgentVersionToolRepository versionToolRepository,
            PromptVersionRepository promptVersionRepository,
            ToolHandlerRegistry handlerRegistry,
            AiInternalProperties properties,
            Clock clock,
            AiMetrics metrics,
            PlatformTransactionManager transactionManager
    ) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
        this.taskRepository = taskRepository;
        this.runRepository = runRepository;
        this.stepRepository = stepRepository;
        this.approvalRepository = approvalRepository;
        this.toolRepository = toolRepository;
        this.versionRepository = versionRepository;
        this.versionToolRepository = versionToolRepository;
        this.promptVersionRepository = promptVersionRepository;
        this.handlerRegistry = handlerRegistry;
        this.properties = properties;
        this.clock = clock;
        this.metrics = metrics;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    // ------------------------------------------------------------- requests

    public record ToolCallRequest(String callId, String toolCode, Map<String, Object> arguments, UUID approvalId) {
    }

    public record ToolCallResponse(int httpStatus, Map<String, Object> body) {
    }

    private enum Outcome {
        SUCCESS, VALIDATION, DENIED, REJECTED, NOT_IMPLEMENTED, ERROR
    }

    private record Prepared(
            String kind,
            UUID workspaceId,
            UUID taskId,
            UUID runId,
            UUID requestedBy,
            UUID agentVersionId,
            UUID stepId,
            int stepIndex,
            String callId,
            String toolCode,
            String riskLevel,
            boolean writeAudit,
            UUID approvalId,
            ToolHandler handler,
            Map<String, Object> arguments,
            ToolCallResponse immediate,
            RuntimeException error
    ) {
        static Prepared pending(UUID ws, UUID taskId, UUID runId, UUID requestedBy, UUID agentVersionId,
                                UUID stepId, int stepIndex, String callId, String toolCode,
                                String riskLevel, UUID approvalId) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("callId", callId);
            body.put("toolCode", toolCode);
            body.put("status", "APPROVAL_PENDING");
            body.put("approvalId", approvalId.toString());
            body.put("stepIndex", stepIndex);
            return new Prepared("PENDING", ws, taskId, runId, requestedBy, agentVersionId, stepId, stepIndex,
                    callId, toolCode, riskLevel, false, approvalId, null, null, new ToolCallResponse(202, body), null);
        }

        static Prepared completed(ToolCallResponse response) {
            return new Prepared("COMPLETED", null, null, null, null, null, null, 0, null, null, null, false,
                    null, null, null, response, null);
        }

        /** State was changed inside the transaction (e.g. lazy approval expiry) and an error must be thrown AFTER commit. */
        static Prepared failure(RuntimeException error) {
            return new Prepared("FAILED", null, null, null, null, null, null, 0, null, null, null, false,
                    null, null, null, null, error);
        }

        static Prepared execute(AgentRun run, AgentTask task, AgentRunStep step, String riskLevel,
                                boolean writeAudit, UUID approvalId, ToolHandler handler,
                                Map<String, Object> arguments) {
            return new Prepared("EXECUTE", run.getWorkspaceId(), task.getId(), run.getId(),
                    task.getRequestedBy(), run.getAgentVersionId(), step.getId(), step.getStepIndex(),
                    step.getCallId(), step.getToolCode(), riskLevel, writeAudit, approvalId, handler,
                    arguments, null, null);
        }
    }

    // ------------------------------------------------------------- tool call

    public ToolCallResponse submitToolCall(UUID runId, ToolCallRequest request) {
        validateRequestSyntax(request);
        Prepared prepared = transactionTemplate.execute(status -> prepareCall(runId, request));
        if (prepared == null) {
            throw new AgentToolExecutionException();
        }
        if (!"EXECUTE".equals(prepared.kind())) {
            if (prepared.error() != null) {
                throw prepared.error();
            }
            return prepared.immediate();
        }
        Map<String, Object> result = null;
        Outcome outcome;
        RuntimeException rejection = null;
        try {
            result = prepared.handler().execute(contextOf(prepared), prepared.arguments());
            if (result == null) {
                result = Map.of();
            }
            outcome = Outcome.SUCCESS;
        } catch (AgentToolValidationException exception) {
            outcome = Outcome.VALIDATION;
        } catch (AgentToolNotImplementedException exception) {
            outcome = Outcome.NOT_IMPLEMENTED;
        } catch (WorkspaceAccessDeniedException exception) {
            outcome = Outcome.DENIED;
        } catch (RuntimeException exception) {
            if (exception instanceof ErrorCodeCarrier carrier && carrier.status().is4xxClientError()) {
                // A domain service rejected the call (validation/not-found/etc.): keep its error contract.
                outcome = Outcome.REJECTED;
                rejection = exception;
            } else {
                log.warn("AI tool handler failed: tool={} reason={}", prepared.toolCode(),
                        exception.getClass().getSimpleName());
                outcome = Outcome.ERROR;
            }
        }
        Map<String, Object> finalResult = result;
        Outcome finalOutcome = outcome;
        RuntimeException finalRejection = rejection;
        transactionTemplate.executeWithoutResult(status -> finishCall(prepared, finalResult, finalOutcome, finalRejection));
        return switch (finalOutcome) {
            case SUCCESS -> new ToolCallResponse(200, executedBody(prepared, finalResult));
            case VALIDATION -> throw new AgentToolValidationException("Tool arguments are invalid.");
            case DENIED -> throw new AgentToolNotAllowedException();
            case REJECTED -> throw finalRejection;
            case NOT_IMPLEMENTED -> throw new AgentToolNotImplementedException();
            case ERROR -> throw new AgentToolExecutionException();
        };
    }

    private ToolCallContext contextOf(Prepared prepared) {
        return new ToolCallContext(prepared.workspaceId(), prepared.taskId(), prepared.runId(),
                prepared.requestedBy(), prepared.agentVersionId(), prepared.callId(), prepared.toolCode());
    }

    private void validateRequestSyntax(ToolCallRequest request) {
        if (request == null) {
            throw new AgentToolValidationException("request body is required.");
        }
        if (request.callId() == null || request.callId().isBlank()
                || request.callId().length() > MAX_CALL_ID_LENGTH
                || !request.callId().matches("^[A-Za-z0-9._:-]+$")) {
            throw new AgentToolValidationException("callId is invalid (1..80 of [A-Za-z0-9._:-]).");
        }
        if (request.toolCode() == null || request.toolCode().isBlank() || request.toolCode().length() > 100) {
            throw new AgentToolValidationException("toolCode is invalid.");
        }
        if (request.arguments() == null) {
            throw new AgentToolValidationException("arguments must be a JSON object.");
        }
    }

    private Prepared prepareCall(UUID runId, ToolCallRequest request) {
        AgentRun run = runRepository.findById(runId).orElseThrow(AgentRunNotFoundException::new);
        UUID ws = run.getWorkspaceId();
        workspaceLookup.lockForUpdate(ws).orElseThrow(WorkspaceAccessDeniedException::new);
        AgentTask task = taskRepository.findByIdAndWorkspaceIdForUpdate(run.getTaskId(), ws)
                .orElseThrow(AgentTaskNotFoundException::new);
        run = runRepository.findByIdAndWorkspaceIdForUpdate(runId, ws)
                .orElseThrow(AgentRunNotFoundException::new);
        Instant now = currentTime();

        // Gate 2: the run must be RUNNING; the task is RUNNING or WAITING_APPROVAL (idempotent repeat
        // of a pending approval call, or the approved retry). A brand-new call while WAITING_APPROVAL
        // has no existing step and is rejected below.
        if (run.getStatus() != AgentRun.Status.RUNNING) {
            throw new InvalidAgentTaskStateException("The run is not active.");
        }
        if (task.getStatus() != AgentTask.Status.RUNNING && task.getStatus() != AgentTask.Status.WAITING_APPROVAL) {
            throw new InvalidAgentTaskStateException("The task is not active.");
        }

        // Gate 3: known ACTIVE tool, whitelisted for the run's agent version, run-safe class.
        AgentTool tool = toolRepository.findByCode(request.toolCode())
                .orElseThrow(AgentToolNotFoundException::new);
        if (tool.getStatus() != AgentTool.Status.ACTIVE) {
            throw new AgentToolNotAllowedException();
        }
        boolean whitelisted = versionToolRepository
                .findByAgentVersionIdAndWorkspaceId(run.getAgentVersionId(), ws).stream()
                .map(AgentVersionTool::getToolId)
                .anyMatch(toolId -> toolId.equals(tool.getId()));
        if (!whitelisted) {
            throw new AgentToolNotAllowedException();
        }
        OperationClass operationClass = runOperationClass(tool);
        if (operationClass == null) {
            // HIGH_RISK_WRITE / FINANCIAL_ACTION tools are Decision execution tools, never run-callable (P0-05 B8).
            throw new AgentToolNotAllowedException();
        }
        ToolHandler handler = handlerRegistry.require(tool.getHandlerKey());

        // Gate 4: the requesting user still holds ai:run and the handler's domain permission.
        requireCallerPermission(task.getRequestedBy(), ws, AiPermissions.RUN);
        requireCallerPermission(task.getRequestedBy(), ws, handler.requiredPermission());

        // Gate 5: arguments validated against the tool input schema (400, nothing persisted).
        JsonSchemaValidator.validate(tool.getInputSchema(), request.arguments());
        String digest = callDigest(tool.getCode(), request.arguments(), runId, request.callId(),
                task.getId(), run.getAgentVersionId());

        var existing = stepRepository.findByRunIdAndCallIdForUpdate(runId, request.callId());
        if (existing.isPresent()) {
            AgentRunStep step = existing.get();
            if (!tool.getCode().equals(step.getToolCode())) {
                throw new AgentDataConflictException("callId was already used for a different tool.");
            }
            if (step.getInputDigest() != null && !step.getInputDigest().equals(digest)) {
                throw new AgentDataConflictException("callId was already used with different arguments.");
            }
            return replayExisting(run, task, tool, handler, step, request, ws, now, operationClass);
        }
        if (request.approvalId() != null) {
            throw AgentApprovalNotAvailableException.notAvailable("No approval was requested for this call.");
        }
        if (task.getStatus() != AgentTask.Status.RUNNING) {
            throw new InvalidAgentTaskStateException("The task is waiting for approval.");
        }

        int stepIndex = nextStepIndex(runId);
        AgentRunStep step = AgentRunStep.start(ws, task.getId(), runId, stepIndex,
                AgentRunStep.StepType.TOOL_CALL, tool.getId(), tool.getCode(), request.callId(), tool.getName(), now);
        step.recordInputDigest(digest);
        boolean writeAudit = isWriteTool(tool);

        if (tool.isRequiresApproval()) {
            step.waitForApproval(now);
            stepRepository.saveAndFlush(step);
            AgentApproval approval = AgentApproval.create(new ApprovalDraft(
                    ws, null, request.callId(), tool.getCode(), tool.getCode(), operationClass,
                    task.getRequestedBy(), task.getRequestedBy(), TARGET_RUN, runId,
                    Map.of("taskId", task.getId().toString(), "callId", request.callId(), "stepIndex", stepIndex),
                    null, request.arguments(), digest, "v1", null, null, null, "v1",
                    approvalRisk(tool), now.plus(properties.getApprovalTtl()),
                    Map.of("toolCode", tool.getCode(), "callId", request.callId(), "argumentsDigest", digest),
                    step.getId()), now);
            approvalRepository.saveAndFlush(approval);
            task.waitForApproval(now);
            taskRepository.saveAndFlush(task);
            run.recordApproval(now);
            runRepository.saveAndFlush(run);
            auditLogService.recordSuccess(task.getRequestedBy(), ws, "AGENT_APPROVAL_REQUESTED",
                    RESOURCE_APPROVAL, approval.getId().toString(), AiAudit.metadata(
                            "taskId", task.getId().toString(), "runId", runId.toString(),
                            "toolCode", tool.getCode(), "expiresAt", approval.getExpiresAt().toString()));
            return Prepared.pending(ws, task.getId(), runId, task.getRequestedBy(), run.getAgentVersionId(),
                    step.getId(), stepIndex, request.callId(), tool.getCode(), tool.getRiskLevel().name(),
                    approval.getId());
        }

        stepRepository.saveAndFlush(step);
        run.recordToolCall(now);
        runRepository.saveAndFlush(run);
        return Prepared.execute(run, task, step, tool.getRiskLevel().name(), writeAudit, null, handler,
                request.arguments());
    }

    private Prepared replayExisting(
            AgentRun run, AgentTask task, AgentTool tool, ToolHandler handler, AgentRunStep step,
            ToolCallRequest request, UUID ws, Instant now, OperationClass operationClass) {
        return switch (step.getStatus()) {
            case WAITING -> {
                if (request.approvalId() == null) {
                    AgentApproval pending = approvalRepository
                            .findFirstByStepIdAndWorkspaceIdAndStatusOrderByCreatedAtDesc(
                                    step.getId(), ws, AgentApproval.Status.PENDING)
                            .orElseThrow(() -> AgentApprovalNotAvailableException.notAvailable(
                                    "The approval for this tool call is no longer pending."));
                    yield Prepared.pending(ws, task.getId(), run.getId(), task.getRequestedBy(),
                            run.getAgentVersionId(), step.getId(), step.getStepIndex(), request.callId(),
                            tool.getCode(), tool.getRiskLevel().name(), pending.getId());
                }
                yield prepareApprovedExecution(run, task, tool, handler, step, request, ws, now, operationClass);
            }
            case SUCCEEDED -> Prepared.completed(new ToolCallResponse(200, executedBody(step, null)));
            case FAILED -> throw failure(step.getErrorCode());
            case DENIED -> throw new AgentToolNotAllowedException();
            case STARTED -> throw new AgentDataConflictException("The tool call is already in progress.");
            default -> throw new AgentDataConflictException("The tool call is in an inconsistent state.");
        };
    }

    private RuntimeException failure(String errorCode) {
        if ("AGENT_TOOL_INPUT_INVALID".equals(errorCode) || "VALIDATION_FAILED".equals(errorCode)) {
            return new AgentToolValidationException("Tool arguments are invalid.");
        }
        if ("AGENT_TOOL_NOT_ALLOWED".equals(errorCode)) {
            return new AgentToolNotAllowedException();
        }
        if ("AGENT_TOOL_NOT_IMPLEMENTED".equals(errorCode)) {
            return new AgentToolNotImplementedException();
        }
        return new AgentDataConflictException("The tool call previously failed.");
    }

    private Prepared prepareApprovedExecution(
            AgentRun run, AgentTask task, AgentTool tool, ToolHandler handler, AgentRunStep step,
            ToolCallRequest request, UUID ws, Instant now, OperationClass operationClass) {
        // The task is WAITING_APPROVAL while the approval is pending, and RUNNING once the
        // approval decision resumed it (design: APPROVED/REJECTED -> RUNNING, retry executes/ends).
        if (task.getStatus() != AgentTask.Status.WAITING_APPROVAL && task.getStatus() != AgentTask.Status.RUNNING) {
            throw new InvalidAgentTaskStateException("The task is not active.");
        }
        AgentApproval approval = approvalRepository.findByIdAndWorkspaceIdForUpdate(request.approvalId(), ws)
                .orElseThrow(AgentApprovalNotFoundException::new);
        if (approval.getDecisionId() != null || approval.getStepId() == null
                || !approval.getStepId().equals(step.getId())
                || approval.getTargetResourceId() == null
                || !approval.getTargetResourceId().equals(run.getId())) {
            throw AgentApprovalNotAvailableException.notAvailable("The approval does not match this tool call.");
        }
        if (approval.getActionRequestId() == null || !approval.getActionRequestId().equals(request.callId())) {
            throw AgentApprovalNotAvailableException.notAvailable("The approval does not match this callId.");
        }
        String digest = callDigest(tool.getCode(), request.arguments(), run.getId(), request.callId(),
                task.getId(), run.getAgentVersionId());
        if (!digest.equals(approval.getPayloadDigest())) {
            throw AgentApprovalNotAvailableException.notAvailable(
                    "The approval payload digest does not match the tool arguments.");
        }
        switch (approval.getStatus()) {
            case PENDING -> {
                if (approval.isExpired(now)) {
                    // Persist EXPIRED (committed with this tx) and fail after commit.
                    expireApproval(approval, now);
                    return Prepared.failure(AgentApprovalNotAvailableException.expired());
                }
                throw AgentApprovalNotAvailableException.notAvailable("The approval is still pending.");
            }
            case APPROVED -> {
                if (approval.isExpired(now)) {
                    expireApproval(approval, now);
                    return Prepared.failure(AgentApprovalNotAvailableException.expired());
                }
                if (approval.getConsumedAt() != null) {
                    throw AgentApprovalNotAvailableException.notAvailable("The approval was already consumed.");
                }
                try {
                    approval.consume(step.getId().toString(), now);
                } catch (IllegalArgumentException | IllegalStateException exception) {
                    throw AgentApprovalNotAvailableException.notAvailable(exception.getMessage());
                }
                approvalRepository.saveAndFlush(approval);
                if (task.getStatus() == AgentTask.Status.WAITING_APPROVAL) {
                    task.resumeFromApproval(now);
                    taskRepository.saveAndFlush(task);
                }
                run.recordToolCall(now);
                runRepository.saveAndFlush(run);
                return Prepared.execute(run, task, step, tool.getRiskLevel().name(), isWriteTool(tool),
                        approval.getId(), handler, request.arguments());
            }
            case EXPIRED -> throw AgentApprovalNotAvailableException.expired();
            case CONSUMED -> throw AgentApprovalNotAvailableException.notAvailable("The approval was already consumed.");
            default -> throw AgentApprovalNotAvailableException.notAvailable("The approval is not available.");
        }
    }

    private void expireApproval(AgentApproval approval, Instant now) {
        try {
            approval.markExpired(now);
        } catch (IllegalStateException exception) {
            return;
        }
        approvalRepository.saveAndFlush(approval);
        auditLogService.recordSuccess(approval.getActorUserId(), approval.getWorkspaceId(),
                "AGENT_APPROVAL_EXPIRED", RESOURCE_APPROVAL, approval.getId().toString(),
                AiAudit.metadata("actionType", approval.getActionType(), "toolCode", approval.getToolCode(),
                        "expiresAt", approval.getExpiresAt().toString(), "trigger", "SYSTEM"));
    }

    private void finishCall(
            Prepared prepared, Map<String, Object> result, Outcome outcome, RuntimeException rejection) {
        transactionTemplate.executeWithoutResult(status -> {
            Instant now = currentTime();
            AgentTask task = taskRepository.findByIdAndWorkspaceIdForUpdate(prepared.taskId(), prepared.workspaceId())
                    .orElseThrow(AgentTaskNotFoundException::new);
            AgentRunStep step = stepRepository.findById(prepared.stepId())
                    .orElseThrow(AgentToolNotFoundException::new);
            boolean success = outcome == Outcome.SUCCESS;
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("toolCode", prepared.toolCode());
            detail.put("callId", prepared.callId());
            detail.put("outcome", success ? "EXECUTED" : outcome.name());
            if (prepared.approvalId() != null) {
                detail.put("approvalId", prepared.approvalId().toString());
            }
            if (success) {
                detail.put("result", boundedResult(result));
                String outputDigest = JsonHashing.sha256Hex(JsonHashing.canonicalJson(result));
                step.complete(AgentRunStep.Status.SUCCEEDED, outputDigest, detail, null, now);
            } else {
                String errorCode = switch (outcome) {
                    case VALIDATION -> "AGENT_TOOL_INPUT_INVALID";
                    case DENIED -> "AGENT_TOOL_NOT_ALLOWED";
                    case REJECTED -> errorCodeOf(rejection);
                    case NOT_IMPLEMENTED -> "AGENT_TOOL_NOT_IMPLEMENTED";
                    default -> "AGENT_TOOL_HANDLER_ERROR";
                };
                step.complete(outcome == Outcome.DENIED ? AgentRunStep.Status.DENIED : AgentRunStep.Status.FAILED,
                        null, detail, errorCode, now);
            }
            stepRepository.saveAndFlush(step);
            metrics.toolCall(prepared.toolCode(), success ? "EXECUTED" : outcome.name());

            if (prepared.writeAudit()) {
                String auditOutcome = success ? "EXECUTED" : outcome.name();
                auditLogService.recordSuccess(task.getRequestedBy(), prepared.workspaceId(), "AGENT_TOOL_CALLED",
                        RESOURCE_RUN, prepared.runId().toString(), AiAudit.metadata(
                                "taskId", prepared.taskId().toString(),
                                "toolCode", prepared.toolCode(),
                                "riskLevel", prepared.riskLevel(),
                                "stepIndex", prepared.stepIndex(),
                                "outcome", auditOutcome,
                                "approvalId", prepared.approvalId() == null ? null : prepared.approvalId().toString()));
            }
        });
    }

    private Map<String, Object> executedBody(AgentRunStep step, UUID approvalId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("callId", step.getCallId());
        body.put("toolCode", step.getToolCode());
        body.put("status", "SUCCEEDED");
        body.put("stepIndex", step.getStepIndex());
        Map<String, Object> detail = step.getDetail();
        Object result = detail == null ? null : detail.get("result");
        body.put("result", result == null ? Map.of() : result);
        if (approvalId != null) {
            body.put("approvalId", approvalId.toString());
        } else if (detail != null && detail.get("approvalId") != null) {
            body.put("approvalId", detail.get("approvalId"));
        }
        return body;
    }

    private Map<String, Object> executedBody(Prepared prepared, Map<String, Object> result) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("callId", prepared.callId());
        body.put("toolCode", prepared.toolCode());
        body.put("status", "SUCCEEDED");
        body.put("stepIndex", prepared.stepIndex());
        body.put("result", boundedResult(result));
        if (prepared.approvalId() != null) {
            body.put("approvalId", prepared.approvalId().toString());
        }
        return body;
    }

    // ------------------------------------------------------------ read sides

    public Map<String, Object> getToolCall(UUID runId, String callId) {
        AgentRun run = runRepository.findById(runId).orElseThrow(AgentRunNotFoundException::new);
        AgentRunStep step = stepRepository.findByRunIdAndCallId(runId, callId)
                .orElseThrow(AgentToolNotFoundException::new);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("callId", step.getCallId());
        body.put("toolCode", step.getToolCode());
        body.put("status", step.getStatus().name());
        body.put("stepIndex", step.getStepIndex());
        if (step.getErrorCode() != null) {
            body.put("errorCode", step.getErrorCode());
        }
        if (step.getOutputDigest() != null) {
            body.put("outputDigest", step.getOutputDigest());
        }
        if (step.getStatus() == AgentRunStep.Status.WAITING) {
            approvalRepository.findFirstByStepIdAndWorkspaceIdAndStatusOrderByCreatedAtDesc(
                    step.getId(), run.getWorkspaceId(), AgentApproval.Status.PENDING)
                    .ifPresent(approval -> body.put("approvalId", approval.getId().toString()));
        } else if (step.getStatus() == AgentRunStep.Status.SUCCEEDED) {
            Map<String, Object> detail = step.getDetail();
            body.put("result", detail == null ? Map.of() : detail.getOrDefault("result", Map.of()));
            if (detail != null && detail.get("approvalId") != null) {
                body.put("approvalId", detail.get("approvalId"));
            }
        }
        return body;
    }

    public Map<String, Object> getApproval(UUID runId, UUID approvalId) {
        AgentRun run = runRepository.findById(runId).orElseThrow(AgentRunNotFoundException::new);
        AgentApproval approval = approvalRepository.findByIdAndWorkspaceId(approvalId, run.getWorkspaceId())
                .orElseThrow(AgentApprovalNotFoundException::new);
        if (approval.getDecisionId() != null || approval.getTargetResourceId() == null
                || !approval.getTargetResourceId().equals(runId)) {
            throw new AgentApprovalNotFoundException();
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("approvalId", approval.getId().toString());
        body.put("status", approval.getStatus().name());
        body.put("runId", runId.toString());
        body.put("callId", approval.getActionRequestId());
        body.put("toolCode", approval.getToolCode());
        body.put("riskLevel", approval.getRiskLevel().name());
        body.put("operationClass", approval.getOperationClass().name());
        body.put("expiresAt", approval.getExpiresAt().toString());
        if (approval.getDecidedAt() != null) {
            body.put("decidedAt", approval.getDecidedAt().toString());
        }
        if (approval.getApproverUserId() != null) {
            body.put("decidedBy", approval.getApproverUserId().toString());
        }
        if (approval.getConsumedAt() != null) {
            body.put("consumedAt", approval.getConsumedAt().toString());
        }
        return body;
    }

    public Map<String, Object> runtimeSpec(UUID agentVersionId) {
        AgentVersion version = versionRepository.findById(agentVersionId)
                .orElseThrow(AgentVersionNotFoundException::new);
        if (version.getStatus() != AgentVersion.Status.PUBLISHED) {
            throw new AgentVersionNotFoundException();
        }
        PromptVersion prompt = promptVersionRepository.findById(version.getPromptVersionId())
                .orElseThrow(AgentVersionNotFoundException::new);
        List<Map<String, Object>> tools = new ArrayList<>();
        for (AgentVersionTool relation : versionToolRepository
                .findByAgentVersionIdAndWorkspaceId(version.getId(), version.getWorkspaceId())) {
            AgentTool tool = toolRepository.findById(relation.getToolId()).orElse(null);
            if (tool == null || tool.getStatus() != AgentTool.Status.ACTIVE) {
                continue;
            }
            OperationClass operationClass = runOperationClass(tool);
            if (operationClass == null) {
                continue; // never expose Decision-only (HIGH/FINANCIAL) tools to the runtime
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("code", tool.getCode());
            item.put("name", tool.getName());
            item.put("description", tool.getDescription());
            item.put("riskLevel", tool.getRiskLevel().name());
            item.put("operationClass", operationClass.name());
            item.put("requiresApproval", tool.isRequiresApproval());
            boolean supported = handlerRegistry.contains(tool.getHandlerKey())
                    && handlerRegistry.require(tool.getHandlerKey()).implemented();
            item.put("supported", supported);
            item.put("inputSchema", tool.getInputSchema());
            item.put("outputSchema", tool.getOutputSchema());
            tools.add(item);
        }
        Map<String, Object> promptView = new LinkedHashMap<>();
        promptView.put("id", prompt.getId().toString());
        promptView.put("code", prompt.getCode());
        promptView.put("version", prompt.getVersion());
        promptView.put("content", prompt.getContent());
        promptView.put("variables", prompt.getVariables());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("agentVersionId", version.getId().toString());
        body.put("agentId", version.getAgentId().toString());
        body.put("version", version.getVersion());
        body.put("model", version.getModel());
        body.put("modelParams", version.getModelParams());
        body.put("promptVersionId", version.getPromptVersionId().toString());
        body.put("prompt", promptView);
        body.put("timeoutSeconds", version.getTimeoutSeconds());
        body.put("maxTokens", version.getMaxTokens());
        body.put("maxCost", version.getMaxCost());
        body.put("tools", tools);
        return body;
    }

    // --------------------------------------------------------------- helpers

    /** Same mapping as the dispatcher: only READ / LOW_RISK_WRITE / PREPARE are run-callable. */
    static OperationClass runOperationClass(AgentTool tool) {
        if (tool.getSideEffect() == AgentTool.SideEffect.READ) {
            return OperationClass.READ;
        }
        if (tool.getRiskLevel() == AgentTool.RiskLevel.LOW) {
            return OperationClass.LOW_RISK_WRITE;
        }
        if (tool.getRiskLevel() == AgentTool.RiskLevel.MEDIUM) {
            return OperationClass.PREPARE;
        }
        return null;
    }

    /**
     * Canonical approval binding digest: sha256(canonicalJson([toolCode, arguments,
     * runId, callId, taskId, agentVersionId])). JsonHashing.canonicalJson sorts object
     * keys, strips insignificant whitespace and normalises BigDecimal scale, so the
     * same logical arguments produce the same digest regardless of JSON key order or
     * numeric representation (1 vs 1.0 stays distinct - clients must send stable types).
     */
    static String callDigest(String toolCode, Map<String, Object> arguments, UUID runId, String callId,
                             UUID taskId, UUID agentVersionId) {
        return JsonHashing.sha256Hex(JsonHashing.canonicalJson(List.of(
                toolCode, arguments == null ? Map.of() : arguments, runId.toString(), callId,
                taskId.toString(), agentVersionId.toString())));
    }

    private static boolean isWriteTool(AgentTool tool) {
        return tool.getSideEffect() == AgentTool.SideEffect.WRITE;
    }

    private static String errorCodeOf(RuntimeException rejection) {
        if (rejection instanceof ErrorCodeCarrier carrier && carrier.code() != null) {
            String code = carrier.code();
            return code.length() <= 60 ? code : code.substring(0, 60);
        }
        return "AGENT_TOOL_REJECTED";
    }

    private static RiskLevel approvalRisk(AgentTool tool) {
        return switch (tool.getRiskLevel()) {
            case LOW -> RiskLevel.LOW;
            case MEDIUM -> RiskLevel.MEDIUM;
            case HIGH -> RiskLevel.HIGH;
        };
    }

    private void requireCallerPermission(UUID userId, UUID workspaceId, String permission) {
        try {
            authorizationService.requirePermission(userId, workspaceId, permission);
        } catch (WorkspaceAccessDeniedException exception) {
            throw new AgentToolNotAllowedException();
        }
    }

    private int nextStepIndex(UUID runId) {
        return stepRepository.findTopByRunIdOrderByStepIndexDesc(runId)
                .map(step -> step.getStepIndex() + 1)
                .orElse(1);
    }

    private Object boundedResult(Map<String, Object> result) {
        Map<String, Object> safe = result == null ? Map.of() : result;
        String canonical = JsonHashing.canonicalJson(safe);
        if (canonical.length() > MAX_RESULT_STORED_BYTES) {
            Map<String, Object> compact = new LinkedHashMap<>();
            compact.put("truncated", true);
            compact.put("digest", JsonHashing.sha256Hex(canonical));
            return compact;
        }
        return safe;
    }

    private Instant currentTime() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
