package com.affiliateos.backend.ai.application;

import com.affiliateos.backend.ai.application.AiExceptions.AgentRunNotFoundException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentRunStateConflictException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentTaskNotFoundException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentToolValidationException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentValidationException;
import com.affiliateos.backend.ai.domain.ActionPolicy;
import com.affiliateos.backend.ai.domain.AgentRun;
import com.affiliateos.backend.ai.domain.AgentRunStep;
import com.affiliateos.backend.ai.domain.AgentTask;
import com.affiliateos.backend.ai.domain.AgentVersion;
import com.affiliateos.backend.ai.domain.AiDecision;
import com.affiliateos.backend.ai.domain.AiDecisionDraft;
import com.affiliateos.backend.ai.domain.AiDecisionEvent;
import com.affiliateos.backend.ai.domain.ModelUsageRecord;
import com.affiliateos.backend.ai.domain.OperationClass;
import com.affiliateos.backend.ai.domain.RiskLevel;
import com.affiliateos.backend.ai.infrastructure.ActionPolicyRepository;
import com.affiliateos.backend.ai.infrastructure.AgentRunRepository;
import com.affiliateos.backend.ai.infrastructure.AgentRunStepRepository;
import com.affiliateos.backend.ai.infrastructure.AgentTaskRepository;
import com.affiliateos.backend.ai.infrastructure.AgentVersionRepository;
import com.affiliateos.backend.ai.infrastructure.AiDecisionEventRepository;
import com.affiliateos.backend.ai.infrastructure.AiDecisionRepository;
import com.affiliateos.backend.ai.infrastructure.ModelUsageRecordRepository;
import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 4.8.5 Python -> Java run callback (design 4.8 §4.1 / §6; decisions of
 * 2027-01-01): validates and persists the run result, steps, model usage and the
 * terminal run/task transition.
 *
 * Decisions:
 *  - usage is always recorded (tokens as reported); cost is Java-owned and
 *    currently 0 with pricingVersion "UNPRICED" until model_pricing is seeded;
 *  - result schema failure: usage/steps recorded, result NOT stored, run and
 *    task become FAILED "SCHEMA_INVALID", HTTP 200 (no retry loop);
 *  - task already terminal: run follows the callback + steps/usage recorded,
 *    task is NOT changed, conflict audited (AGENT_CALLBACK_CONFLICT);
 *  - duplicate callback with the same terminal status -> 200 {duplicate:true}
 *    and no second usage/steps/audit; a different terminal status -> 409;
 *  - proposals (4.8.7): shape-validated proposals of a schema-valid SUCCEEDED run
 *    are converted into immutable ai_decisions records (server-classified from
 *    action_policies; dedupe_key = sha256(taskId|runId|proposalIndex|action
 *    canonical)). An action_type not registered as ACTIVE is rejected per
 *    proposal (step + AI_DECISION_PROPOSAL_REJECTED audit) and creates no
 *    Decision. Proposals of a failed/schema-invalid run are recorded as steps
 *    only (SKIPPED). Phase B never creates approval rows and never executes;
 *    accept/reject is record-only (AiDecisionService).
 *
 * Lock order: Workspace -> AgentTask -> AgentRun (short transaction). Every
 * mutating step re-reads state after locking.
 */
public class AgentCallbackService {

    private static final String RESOURCE_TASK = "AGENT_TASK";
    private static final String RESOURCE_RUN = "AGENT_RUN";
    private static final String RESOURCE_DECISION = "AI_DECISION";
    private static final int MAX_USAGE_ITEMS = 200;
    private static final int MAX_STEPS = 200;
    private static final int MAX_PROPOSALS = 50;
    private static final int MAX_RESULT_BYTES = 256 * 1024;
    private static final int MAX_TOKEN_VALUE = 10_000_000;
    private static final int MAX_LATENCY_MS = 3_600_000;
    private static final int MAX_DURATION_MS = 86_400_000;
    private static final int MAX_STEP_INDEX = 100_000;
    private static final int MAX_ERROR_CODE = 60;
    private static final BigDecimal ZERO_COST = BigDecimal.ZERO;
    private static final String COST_CURRENCY = "USD";
    private static final String PRICING_VERSION = "UNPRICED";

    private final WorkspaceLookup workspaceLookup;
    private final AuditLogService auditLogService;
    private final AgentTaskRepository taskRepository;
    private final AgentRunRepository runRepository;
    private final AgentRunStepRepository stepRepository;
    private final AgentVersionRepository versionRepository;
    private final ModelUsageRecordRepository usageRepository;
    private final ActionPolicyRepository actionPolicyRepository;
    private final AiDecisionRepository decisionRepository;
    private final AiDecisionEventRepository decisionEventRepository;
    private final Clock clock;
    private final AiMetrics metrics;
    private final TransactionTemplate transactionTemplate;

    public AgentCallbackService(
            WorkspaceLookup workspaceLookup,
            AuditLogService auditLogService,
            AgentTaskRepository taskRepository,
            AgentRunRepository runRepository,
            AgentRunStepRepository stepRepository,
            AgentVersionRepository versionRepository,
            ModelUsageRecordRepository usageRepository,
            ActionPolicyRepository actionPolicyRepository,
            AiDecisionRepository decisionRepository,
            AiDecisionEventRepository decisionEventRepository,
            Clock clock,
            AiMetrics metrics,
            PlatformTransactionManager transactionManager
    ) {
        this.workspaceLookup = workspaceLookup;
        this.auditLogService = auditLogService;
        this.taskRepository = taskRepository;
        this.runRepository = runRepository;
        this.stepRepository = stepRepository;
        this.versionRepository = versionRepository;
        this.usageRepository = usageRepository;
        this.actionPolicyRepository = actionPolicyRepository;
        this.decisionRepository = decisionRepository;
        this.decisionEventRepository = decisionEventRepository;
        this.clock = clock;
        this.metrics = metrics;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    // ------------------------------------------------------------- contract

    public enum CallbackStatus {
        SUCCEEDED, FAILED, CANCELLED, TIMED_OUT
    }

    public record UsageItem(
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

    public record StepItem(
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

    public record ProposalItem(
            String actionType,
            Map<String, Object> target,
            Map<String, Object> params,
            Map<String, Object> budgetImpact,
            Map<String, Object> expectedImpact,
            Double confidence,
            String objective
    ) {
    }

    public record Command(
            String status,
            Map<String, Object> result,
            String errorCode,
            List<UsageItem> usage,
            List<StepItem> steps,
            List<ProposalItem> proposals
    ) {
    }

    private record ValidatedUsage(
            String provider,
            String model,
            int promptTokens,
            int completionTokens,
            int totalTokens,
            Integer cachedInputTokens,
            Integer reasoningTokens,
            Integer latencyMs,
            ModelUsageRecord.Status status,
            String errorCode
    ) {
    }

    private record ValidatedStep(
            AgentRunStep.StepType stepType,
            AgentRunStep.Status status,
            String toolCode,
            String callId,
            String name,
            int durationMs,
            String errorCode
    ) {
    }

    private record ValidatedProposal(
            String actionType,
            String objective,
            Map<String, Object> target,
            Map<String, Object> params,
            Map<String, Object> budgetImpact,
            Map<String, Object> expectedImpact,
            Double confidence
    ) {
        int objectiveLength() {
            return objective.length();
        }

        boolean hasBudgetImpact() {
            return budgetImpact != null;
        }
    }

    private record ProposalOutcome(int created, int duplicate, int rejected) {
    }

    private record Validated(
            CallbackStatus status,
            Map<String, Object> result,
            String errorCode,
            List<ValidatedUsage> usage,
            List<ValidatedStep> steps,
            List<ValidatedProposal> proposals
    ) {
    }

    // ---------------------------------------------------------------- entry

    public Map<String, Object> handle(UUID runId, Command command) {
        Validated validated;
        try {
            validated = validate(command);
        } catch (AgentValidationException exception) {
            metrics.callback("INVALID");
            throw exception;
        }
        Map<String, Object> body;
        try {
            body = transactionTemplate.execute(status -> apply(runId, validated));
        } catch (AgentRunStateConflictException exception) {
            metrics.callback("CONFLICT");
            throw exception;
        } catch (AgentRunNotFoundException | AgentTaskNotFoundException exception) {
            metrics.callback("NOT_FOUND");
            throw exception;
        } catch (RuntimeException exception) {
            metrics.callback("ERROR");
            throw exception;
        }
        if (body == null) {
            throw new AgentToolValidationException("Callback could not be applied.");
        }
        return body;
    }

    // --------------------------------------------------------------- apply

    private Map<String, Object> apply(UUID runId, Validated validated) {
        AgentRun run = runRepository.findById(runId).orElseThrow(AgentRunNotFoundException::new);
        UUID ws = run.getWorkspaceId();
        workspaceLookup.lockForUpdate(ws).orElseThrow(WorkspaceAccessDeniedException::new);
        AgentTask task = taskRepository.findByIdAndWorkspaceIdForUpdate(run.getTaskId(), ws)
                .orElseThrow(AgentTaskNotFoundException::new);
        run = runRepository.findByIdAndWorkspaceIdForUpdate(runId, ws)
                .orElseThrow(AgentRunNotFoundException::new);
        Instant now = currentTime();

        // Duplicate / conflict guard: the run is already terminal.
        if (run.getStatus() != AgentRun.Status.RUNNING) {
            if (isDuplicate(run, validated.status())) {
                // A SUCCEEDED callback rejected by output-schema validation is the only case
                // where the replay status differs from the stored terminal run status; the
                // duplicate response mirrors the stored outcome (schemaValid=false).
                Boolean duplicateSchemaValid = isSchemaInvalidReplay(run, validated.status()) ? Boolean.FALSE : null;
                metrics.callback("DUPLICATE");
                return body(run, task, true, duplicateSchemaValid, null);
            }
            throw new AgentRunStateConflictException();
        }

        int promptSum = 0;
        int completionSum = 0;
        for (ValidatedUsage item : validated.usage()) {
            ModelUsageRecord record = ModelUsageRecord.create(new ModelUsageRecord.NewUsage(
                    run.getWorkspaceId(), run.getTaskId(), run.getId(), null,
                    item.provider(), item.model(), null,
                    item.promptTokens(), item.completionTokens(), item.totalTokens(),
                    item.cachedInputTokens(), item.reasoningTokens(),
                    ZERO_COST, COST_CURRENCY, PRICING_VERSION,
                    item.latencyMs(), item.status(), item.errorCode(), now), now);
            usageRepository.save(record);
            metrics.usage(item.provider(), item.model(), item.totalTokens());
            promptSum += item.promptTokens();
            completionSum += item.completionTokens();
        }

        boolean schemaFailed = false;
        Boolean schemaValid = null;
        if (validated.status() == CallbackStatus.SUCCEEDED) {
            AgentVersion version = versionRepository.findById(run.getAgentVersionId()).orElse(null);
            Map<String, Object> outputSchema = version == null ? null : version.getOutputSchema();
            if (outputSchema != null && !outputSchema.isEmpty()) {
                try {
                    JsonSchemaValidator.validate(outputSchema, validated.result());
                    schemaValid = Boolean.TRUE;
                } catch (AgentToolValidationException exception) {
                    schemaFailed = true;
                    schemaValid = Boolean.FALSE;
                }
            }
        }

        appendSteps(run, task, validated, now);
        // 4.8.7: schema-valid SUCCEEDED proposals become immutable Decision records;
        // proposal steps are appended after the payload steps (stable step order).
        ProposalOutcome proposals = processProposals(run, task, validated, schemaFailed, now);

        // Usage aggregate (tokens; cost 0 = UNPRICED); gateway counters are preserved.
        run.applyUsage(promptSum, completionSum, ZERO_COST, run.getCostCurrency(), now);

        boolean taskActive = isTaskActive(task);
        AgentTask.Status taskFrom = task.getStatus();
        String auditError = null;
        switch (validated.status()) {
            case SUCCEEDED -> {
                if (schemaFailed) {
                    run.fail("SCHEMA_INVALID", "Result failed output schema validation.", now);
                    if (taskActive) {
                        task.fail(run.getId(), "SCHEMA_INVALID", now);
                        auditError = "SCHEMA_INVALID";
                    }
                } else {
                    run.succeed(validated.result(), now);
                    if (taskActive) {
                        task.succeed(run.getId(), now);
                    }
                }
            }
            case FAILED -> {
                run.fail(validated.errorCode(), "The agent run failed.", now);
                if (taskActive) {
                    task.fail(run.getId(), validated.errorCode(), now);
                    auditError = validated.errorCode();
                }
            }
            case CANCELLED -> {
                run.cancel(now);
                if (taskActive) {
                    task.cancel(task.getRequestedBy(), now);
                }
            }
            case TIMED_OUT -> {
                run.timeOut(now);
                if (taskActive) {
                    task.timeOut(run.getId(), now);
                    auditError = "TIMEOUT";
                }
            }
        }
        if (taskActive) {
            taskRepository.saveAndFlush(task);
            // A schema-invalid SUCCEEDED callback is audited as a task failure (SCHEMA_INVALID).
            auditTask(task, run, schemaFailed ? CallbackStatus.FAILED : validated.status(), taskFrom,
                    schemaFailed ? "SCHEMA_INVALID" : auditError, now);
        } else {
            // Task reached a terminal state first (cancelled/timed out): only the run follows the
            // callback; steps/usage were still recorded and the conflict is audited.
            auditConflict(task, run, validated);
        }
        runRepository.saveAndFlush(run);
        metrics.callback(schemaFailed ? "SCHEMA_INVALID" : validated.status().name());
        return body(run, task, false, schemaFailed ? Boolean.FALSE : schemaValid, proposals);
    }

    private void appendSteps(AgentRun run, AgentTask task, Validated validated, Instant now) {
        int index = stepRepository.findTopByRunIdOrderByStepIndexDesc(run.getId())
                .map(AgentRunStep::getStepIndex)
                .orElse(0);
        for (ValidatedStep item : validated.steps()) {
            if (item.stepType() == AgentRunStep.StepType.TOOL_CALL && item.callId() != null
                    && stepRepository.findByRunIdAndCallId(run.getId(), item.callId()).isPresent()) {
                continue; // the tool gateway already recorded this call (callId idempotency)
            }
            index++;
            AgentRunStep step = AgentRunStep.start(
                    run.getWorkspaceId(), task.getId(), run.getId(), index,
                    item.stepType(), null, item.toolCode(), item.callId(), item.name(),
                    now.minusMillis(item.durationMs()));
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("source", "CALLBACK");
            detail.put("stepType", item.stepType().name());
            if (item.name() != null && !item.name().isBlank()) {
                detail.put("name", item.name());
            }
            step.complete(item.status(), null, detail, item.errorCode(), now);
            stepRepository.save(step);
        }
    }

    /**
     * 4.8.7 proposals -> Decisions. Shape validation already happened (a bad shape
     * rejects the whole callback with 400 before any side effect). Here each
     * proposal is classified server-side:
     *  - run not SUCCEEDED or output schema invalid -> step only, outcome SKIPPED;
     *  - action_type not in action_policies (or DISABLED) -> outcome POLICY_REJECTED,
     *    audit AI_DECISION_PROPOSAL_REJECTED, no Decision;
     *  - dedupe_key already exists -> outcome DUPLICATE (idempotent, no new row);
     *  - otherwise an immutable Decision is created (origin AI, server risk/class/
     *    approval requirement from the policy, digest bound to the action) with a
     *    CREATED history event and audit AI_DECISION_CREATED.
     */
    private ProposalOutcome processProposals(
            AgentRun run, AgentTask task, Validated validated, boolean schemaFailed, Instant now) {
        if (validated.proposals().isEmpty()) {
            return new ProposalOutcome(0, 0, 0);
        }
        int index = stepRepository.findTopByRunIdOrderByStepIndexDesc(run.getId())
                .map(AgentRunStep::getStepIndex)
                .orElse(0);
        boolean convertible = validated.status() == CallbackStatus.SUCCEEDED && !schemaFailed;
        int created = 0;
        int duplicate = 0;
        int rejected = 0;
        int proposalIndex = 0;
        for (ValidatedProposal proposal : validated.proposals()) {
            proposalIndex++;
            index++;
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("source", "CALLBACK");
            detail.put("kind", "PROPOSAL");
            detail.put("actionType", proposal.actionType());
            detail.put("objectiveLength", proposal.objectiveLength());
            detail.put("hasBudgetImpact", proposal.hasBudgetImpact());
            if (proposal.confidence() != null) {
                detail.put("confidence", proposal.confidence());
            }
            String outcome;
            String decisionId = null;
            String code = null;
            if (!convertible) {
                outcome = "SKIPPED";
                code = schemaFailed ? "SCHEMA_INVALID" : "RUN_NOT_SUCCEEDED";
            } else {
                ActionPolicy policy = actionPolicyRepository.findById(proposal.actionType())
                        .filter(candidate -> candidate.getStatus() == ActionPolicy.Status.ACTIVE)
                        .orElse(null);
                if (policy == null) {
                    outcome = "POLICY_REJECTED";
                    code = "AI_DECISION_ACTION_NOT_ALLOWED";
                    rejected++;
                    metrics.decision("POLICY_REJECTED");
                    auditLogService.recordSuccess(task.getRequestedBy(), run.getWorkspaceId(),
                            "AI_DECISION_PROPOSAL_REJECTED", RESOURCE_RUN, run.getId().toString(),
                            AiAudit.metadata(
                                    "taskId", task.getId().toString(),
                                    "runId", run.getId().toString(),
                                    "code", code,
                                    "actionType", proposal.actionType(),
                                    "trigger", "CALLBACK"));
                } else {
                    String dedupeKey = decisionDedupeKey(task, run, proposalIndex, proposal);
                    AiDecision existing = decisionRepository
                            .findByWorkspaceIdAndDedupeKey(run.getWorkspaceId(), dedupeKey)
                            .orElse(null);
                    if (existing != null) {
                        outcome = "DUPLICATE";
                        duplicate++;
                        metrics.decision("DUPLICATE");
                        decisionId = existing.getId().toString();
                    } else {
                        AiDecision decision = createDecision(task, run, proposal, policy, dedupeKey, validated, now);
                        decisionRepository.saveAndFlush(decision);
                        decisionEventRepository.save(AiDecisionEvent.append(
                                run.getWorkspaceId(), decision.getId(), AiDecisionEvent.EventType.CREATED,
                                null, AiDecision.Status.PROPOSED, AiDecisionEvent.ActorType.SYSTEM,
                                task.getRequestedBy(),
                                AiAudit.metadata(
                                        "agentTaskId", task.getId().toString(),
                                        "agentRunId", run.getId().toString(),
                                        "actionType", proposal.actionType(),
                                        "operationClass", policy.getOperationClass().name(),
                                        "riskLevel", decision.getRiskLevel().name(),
                                        "approvalRequirement", decision.getApprovalRequirement().name(),
                                        "policyVersion", policy.getPolicyVersion(),
                                        "actionPayloadDigest", decision.getActionPayloadDigest(),
                                        "trigger", "CALLBACK"),
                                now));
                        run.recordDecision(now);
                        outcome = "CREATED";
                        created++;
                        metrics.decision("CREATED");
                        decisionId = decision.getId().toString();
                        auditLogService.recordSuccess(task.getRequestedBy(), run.getWorkspaceId(),
                                "AI_DECISION_CREATED", RESOURCE_DECISION, decision.getId().toString(),
                                AiAudit.metadata(
                                        "agentId", task.getAgentId() == null ? null : task.getAgentId().toString(),
                                        "agentVersionId", run.getAgentVersionId() == null ? null : run.getAgentVersionId().toString(),
                                        "agentTaskId", task.getId().toString(),
                                        "agentRunId", run.getId().toString(),
                                        "actionType", proposal.actionType(),
                                        "operationClass", policy.getOperationClass().name(),
                                        "riskLevel", decision.getRiskLevel().name(),
                                        "approvalRequirement", decision.getApprovalRequirement().name(),
                                        "policyVersion", policy.getPolicyVersion(),
                                        "digest", decision.getActionPayloadDigest(),
                                        "origin", "AI",
                                        "trigger", "CALLBACK"));
                    }
                }
            }
            detail.put("outcome", outcome);
            if (decisionId != null) {
                detail.put("decisionId", decisionId);
            }
            if (code != null) {
                detail.put("code", code);
            }
            AgentRunStep step = AgentRunStep.start(
                    run.getWorkspaceId(), task.getId(), run.getId(), index,
                    AgentRunStep.StepType.VALIDATION, null, null, null, "PROPOSAL", now);
            step.complete(AgentRunStep.Status.SUCCEEDED, null, detail, null, now);
            stepRepository.save(step);
        }
        return new ProposalOutcome(created, duplicate, rejected);
    }

    private AiDecision createDecision(
            AgentTask task, AgentRun run, ValidatedProposal proposal, ActionPolicy policy,
            String dedupeKey, Validated validated, Instant now) {
        Map<String, Object> proposedAction = new LinkedHashMap<>();
        proposedAction.put("action_type", proposal.actionType());
        if (policy.getToolCode() != null) {
            proposedAction.put("tool_code", policy.getToolCode());
        }
        proposedAction.put("target", new LinkedHashMap<>(proposal.target()));
        proposedAction.put("params", new LinkedHashMap<>(proposal.params()));
        if (proposal.budgetImpact() != null) {
            proposedAction.put("budget_impact", new LinkedHashMap<>(proposal.budgetImpact()));
        }
        proposedAction.put("schema_version", "v1");

        Map<String, Object> inputSnapshot = new LinkedHashMap<>();
        inputSnapshot.put("source", "AGENT_RUN");
        inputSnapshot.put("agentTaskId", task.getId().toString());
        inputSnapshot.put("agentRunId", run.getId().toString());
        inputSnapshot.put("agentVersionId", run.getAgentVersionId() == null ? null : run.getAgentVersionId().toString());
        inputSnapshot.put("resultDigest", validated.result() == null ? null
                : JsonHashing.sha256Hex(JsonHashing.canonicalJson(validated.result())));
        inputSnapshot.put("stepsReported", validated.steps().size());
        inputSnapshot.put("proposalsReported", validated.proposals().size());
        inputSnapshot.put("trigger", "CALLBACK");

        Map<String, Object> budgetForDigest = proposal.budgetImpact() == null ? Map.of() : proposal.budgetImpact();
        String actionPayloadDigest = JsonHashing.sha256Hex(JsonHashing.canonicalJson(Arrays.asList(
                proposal.actionType(), String.valueOf(policy.getToolCode()),
                proposal.target(), proposal.params(), budgetForDigest)));

        AiDecisionDraft draft = new AiDecisionDraft(
                run.getWorkspaceId(),
                task.getAgentId(),
                run.getAgentVersionId(),
                task.getId(),
                run.getId(),
                AiDecision.Origin.AI,
                proposal.objective(),
                inputSnapshot,
                null,
                proposedAction,
                proposal.expectedImpact() == null ? null : new LinkedHashMap<>(proposal.expectedImpact()),
                riskLevelOf(policy.getOperationClass()),
                policy.getOperationClass(),
                proposal.confidence() == null ? null : BigDecimal.valueOf(proposal.confidence()),
                policy.isRequiresApproval()
                        ? AiDecision.ApprovalRequirement.REQUIRED : AiDecision.ApprovalRequirement.NONE,
                actionPayloadDigest,
                policy.getPolicyVersion(),
                task.getRequestedBy(),
                dedupeKey,
                null,
                targetResourceType(proposal.target()),
                targetResourceId(proposal.target()),
                task.getRequestedBy());
        return AiDecision.create(draft, now);
    }

    private static String decisionDedupeKey(
            AgentTask task, AgentRun run, int proposalIndex, ValidatedProposal proposal) {
        return JsonHashing.sha256Hex(JsonHashing.canonicalJson(Arrays.asList(
                task.getId().toString(), run.getId().toString(), proposalIndex,
                proposal.actionType(), proposal.target(), proposal.params())));
    }

    private static RiskLevel riskLevelOf(OperationClass operationClass) {
        return switch (operationClass) {
            case READ -> RiskLevel.LOW;
            case PREPARE -> RiskLevel.LOW;
            case LOW_RISK_WRITE -> RiskLevel.MEDIUM;
            case HIGH_RISK_WRITE -> RiskLevel.HIGH;
            case FINANCIAL_ACTION -> RiskLevel.CRITICAL;
        };
    }

    private static String targetResourceType(Map<String, Object> target) {
        Object value = target.get("resourceType") != null ? target.get("resourceType") : target.get("resource_type");
        if (value == null) {
            return null;
        }
        String text = value.toString().trim();
        return text.isEmpty() || text.length() > 40 ? null : text;
    }

    private static UUID targetResourceId(Map<String, Object> target) {
        Object value = target.get("resourceId") != null ? target.get("resourceId") : target.get("resource_id");
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value.toString());
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private void auditTask(
            AgentTask task, AgentRun run, CallbackStatus status, AgentTask.Status taskFrom,
            String errorCode, Instant now) {
        String action = switch (status) {
            case SUCCEEDED -> "AGENT_TASK_SUCCEEDED";
            case FAILED -> "AGENT_TASK_FAILED";
            case CANCELLED -> "AGENT_TASK_CANCELLED";
            case TIMED_OUT -> "AGENT_TASK_TIMED_OUT";
        };
        auditLogService.recordSuccess(task.getRequestedBy(), task.getWorkspaceId(), action,
                RESOURCE_TASK, task.getId().toString(), AiAudit.metadata(
                        "runId", run.getId().toString(),
                        "attempt", run.getAttempt(),
                        "statusFrom", taskFrom.name(),
                        "statusTo", task.getStatus().name(),
                        "errorCode", errorCode,
                        "tokensTotal", run.getTokensTotal(),
                        "costAmount", run.getCostAmount(),
                        "costCurrency", run.getCostCurrency(),
                        "trigger", "SYSTEM"));
    }

    private void auditConflict(AgentTask task, AgentRun run, Validated validated) {
        auditLogService.recordSuccess(task.getRequestedBy(), task.getWorkspaceId(), "AGENT_CALLBACK_CONFLICT",
                RESOURCE_RUN, run.getId().toString(), AiAudit.metadata(
                        "taskId", task.getId().toString(),
                        "taskStatus", task.getStatus().name(),
                        "runStatus", run.getStatus().name(),
                        "callbackStatus", validated.status().name(),
                        "trigger", "SYSTEM"));
    }

    /**
     * Idempotency rule (4.8.5 P2-1): a replay of the same terminal callback is a
     * duplicate when the run's terminal status matches the callback status, or when
     * the run ended FAILED/SCHEMA_INVALID because a SUCCEEDED callback failed output
     * schema validation (the caller replays the same SUCCEEDED payload). Any other
     * different terminal status is a conflict (409).
     */
    private static boolean isDuplicate(AgentRun run, CallbackStatus status) {
        return run.getStatus().name().equals(status.name()) || isSchemaInvalidReplay(run, status);
    }

    private static boolean isSchemaInvalidReplay(AgentRun run, CallbackStatus status) {
        return status == CallbackStatus.SUCCEEDED
                && run.getStatus() == AgentRun.Status.FAILED
                && "SCHEMA_INVALID".equals(run.getErrorCode());
    }

    private static boolean isTaskActive(AgentTask task) {
        return task.getStatus() != AgentTask.Status.SUCCEEDED
                && task.getStatus() != AgentTask.Status.FAILED
                && task.getStatus() != AgentTask.Status.TIMED_OUT
                && task.getStatus() != AgentTask.Status.CANCELLED;
    }

    private Map<String, Object> body(
            AgentRun run, AgentTask task, boolean duplicate, Boolean schemaValid, ProposalOutcome proposals) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("runId", run.getId().toString());
        body.put("status", run.getStatus().name());
        body.put("taskStatus", task.getStatus().name());
        body.put("duplicate", duplicate);
        if (schemaValid != null) {
            body.put("schemaValid", schemaValid);
        }
        if (run.getErrorCode() != null) {
            body.put("errorCode", run.getErrorCode());
        }
        if (proposals != null) {
            body.put("decisionsCreated", proposals.created());
            body.put("decisionsDuplicate", proposals.duplicate());
            body.put("decisionsRejected", proposals.rejected());
        }
        return body;
    }

    // ------------------------------------------------------------ validation

    private Validated validate(Command command) {
        if (command == null) {
            throw new AgentValidationException("The callback body is required.");
        }
        CallbackStatus status = parseStatus(command.status());
        String errorCode = trimToNull(command.errorCode());
        if (errorCode != null && errorCode.length() > MAX_ERROR_CODE) {
            throw new AgentValidationException("errorCode is too long.");
        }
        if (status == CallbackStatus.FAILED && errorCode == null) {
            throw new AgentValidationException("errorCode is required for a FAILED callback.");
        }
        if (errorCode == null) {
            errorCode = switch (status) {
                case CANCELLED -> "CANCELLED";
                case TIMED_OUT -> "TIMEOUT";
                default -> null;
            };
        }
        Map<String, Object> result = command.result();
        if (result != null && JsonHashing.canonicalJson(result).length() > MAX_RESULT_BYTES) {
            throw new AgentValidationException("result is too large.");
        }
        List<UsageItem> usageItems = command.usage() == null ? List.of() : command.usage();
        if (usageItems.size() > MAX_USAGE_ITEMS) {
            throw new AgentValidationException("usage contains too many items.");
        }
        List<ValidatedUsage> usage = usageItems.stream().map(this::validateUsage).toList();
        List<StepItem> stepItems = command.steps() == null ? List.of() : command.steps();
        if (stepItems.size() > MAX_STEPS) {
            throw new AgentValidationException("steps contains too many items.");
        }
        List<ValidatedStep> steps = stepItems.stream().map(this::validateStep).toList();
        List<ProposalItem> proposalItems = command.proposals() == null ? List.of() : command.proposals();
        if (proposalItems.size() > MAX_PROPOSALS) {
            throw new AgentValidationException("proposals contains too many items.");
        }
        List<ValidatedProposal> proposals = proposalItems.stream().map(this::validateProposal).toList();
        return new Validated(status, result, errorCode, usage, steps, proposals);
    }

    private CallbackStatus parseStatus(String value) {
        if (value == null || value.isBlank()) {
            throw new AgentValidationException("status is required.");
        }
        try {
            return CallbackStatus.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new AgentValidationException("status is invalid.");
        }
    }

    private ValidatedUsage validateUsage(UsageItem item) {
        if (item == null) {
            throw new AgentValidationException("usage item is invalid.");
        }
        String provider = requireText(item.provider(), 40, "usage.provider");
        String model = requireText(item.model(), 80, "usage.model");
        int prompt = requireToken(item.promptTokens(), "usage.promptTokens");
        int completion = requireToken(item.completionTokens(), "usage.completionTokens");
        int total = requireToken(item.totalTokens(), "usage.totalTokens");
        if (total == 0 && (prompt > 0 || completion > 0)) {
            total = prompt + completion;
            if (total > MAX_TOKEN_VALUE) {
                throw new AgentValidationException("usage.totalTokens is out of range.");
            }
        }
        Integer cached = optionalToken(item.cachedInputTokens(), "usage.cachedInputTokens");
        Integer reasoning = optionalToken(item.reasoningTokens(), "usage.reasoningTokens");
        Integer latency = optionalNonNegative(item.latencyMs(), "usage.latencyMs");
        if (latency != null && latency > MAX_LATENCY_MS) {
            throw new AgentValidationException("usage.latencyMs is out of range.");
        }
        ModelUsageRecord.Status status = "FAILED".equalsIgnoreCase(trimToNull(item.status()))
                ? ModelUsageRecord.Status.FAILED : ModelUsageRecord.Status.SUCCESS;
        String errorCode = trimToNull(item.errorCode());
        if (errorCode != null && errorCode.length() > MAX_ERROR_CODE) {
            throw new AgentValidationException("usage.errorCode is too long.");
        }
        return new ValidatedUsage(provider, model, prompt, completion, total, cached, reasoning, latency, status, errorCode);
    }

    private ValidatedStep validateStep(StepItem item) {
        if (item == null) {
            throw new AgentValidationException("step item is invalid.");
        }
        AgentRunStep.StepType type = parseStepType(item.stepType());
        AgentRunStep.Status status = parseStepStatus(item.status());
        if (item.stepIndex() != null && (item.stepIndex() < 1 || item.stepIndex() > MAX_STEP_INDEX)) {
            throw new AgentValidationException("step.stepIndex is out of range.");
        }
        String toolCode = optionalText(item.toolCode(), 100, "step.toolCode");
        if (toolCode != null && !toolCode.matches("^[a-z][a-z0-9_.]*$")) {
            throw new AgentValidationException("step.toolCode is invalid.");
        }
        String callId = optionalText(item.callId(), 80, "step.callId");
        if (callId != null && !callId.matches("^[A-Za-z0-9_-]{1,80}$")) {
            throw new AgentValidationException("step.callId is invalid.");
        }
        String name = optionalText(item.name(), 120, "step.name");
        String errorCode = optionalText(item.errorCode(), MAX_ERROR_CODE, "step.errorCode");
        int duration = item.durationMs() == null ? 0 : item.durationMs();
        if (duration < 0) {
            throw new AgentValidationException("step.durationMs must not be negative.");
        }
        if (duration > MAX_DURATION_MS) {
            throw new AgentValidationException("step.durationMs is out of range.");
        }
        return new ValidatedStep(type, status, toolCode, callId, name, duration, errorCode);
    }

    private ValidatedProposal validateProposal(ProposalItem item) {
        if (item == null) {
            throw new AgentValidationException("proposal item is invalid.");
        }
        String actionType = requireText(item.actionType(), 80, "proposal.actionType");
        if (!actionType.matches("^[a-z][a-z0-9_.]*$")) {
            throw new AgentValidationException("proposal.actionType is invalid.");
        }
        String objective = requireText(item.objective(), 500, "proposal.objective");
        if (item.target() == null || item.params() == null) {
            throw new AgentValidationException("proposal.target and proposal.params are required.");
        }
        Double confidence = item.confidence();
        if (confidence != null && (confidence < 0.0 || confidence > 1.0)) {
            throw new AgentValidationException("proposal.confidence must be between 0 and 1.");
        }
        return new ValidatedProposal(
                actionType, objective,
                new LinkedHashMap<>(item.target()),
                new LinkedHashMap<>(item.params()),
                item.budgetImpact() == null ? null : new LinkedHashMap<>(item.budgetImpact()),
                item.expectedImpact() == null ? null : new LinkedHashMap<>(item.expectedImpact()),
                confidence);
    }

    private AgentRunStep.StepType parseStepType(String value) {
        try {
            return AgentRunStep.StepType.valueOf(requireText(value, 20, "step.stepType").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new AgentValidationException("step.stepType is invalid.");
        }
    }

    private AgentRunStep.Status parseStepStatus(String value) {
        AgentRunStep.Status status;
        try {
            status = AgentRunStep.Status.valueOf(requireText(value, 20, "step.status").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new AgentValidationException("step.status is invalid.");
        }
        if (status == AgentRunStep.Status.STARTED || status == AgentRunStep.Status.WAITING) {
            throw new AgentValidationException("step.status must be terminal in a callback.");
        }
        return status;
    }

    private static String requireText(String value, int maxLength, String field) {
        String trimmed = trimToNull(value);
        if (trimmed == null || trimmed.length() > maxLength) {
            throw new AgentValidationException(field + " is invalid.");
        }
        return trimmed;
    }

    private static String optionalText(String value, int maxLength, String field) {
        String trimmed = trimToNull(value);
        if (trimmed != null && trimmed.length() > maxLength) {
            throw new AgentValidationException(field + " is too long.");
        }
        return trimmed;
    }

    private static int requireToken(Integer value, String field) {
        int number = value == null ? 0 : value;
        if (number < 0 || number > MAX_TOKEN_VALUE) {
            throw new AgentValidationException(field + " is out of range.");
        }
        return number;
    }

    private static Integer optionalToken(Integer value, String field) {
        if (value == null) {
            return null;
        }
        if (value < 0 || value > MAX_TOKEN_VALUE) {
            throw new AgentValidationException(field + " is out of range.");
        }
        return value;
    }

    private static Integer optionalNonNegative(Integer value, String field) {
        if (value == null) {
            return null;
        }
        if (value < 0) {
            throw new AgentValidationException(field + " must not be negative.");
        }
        return value;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private Instant currentTime() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
