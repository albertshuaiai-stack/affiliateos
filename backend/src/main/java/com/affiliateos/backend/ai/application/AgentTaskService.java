package com.affiliateos.backend.ai.application;

import com.affiliateos.backend.ai.application.AiExceptions.AgentNotFoundException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentRunNotFoundException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentTaskNotFoundException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentValidationException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentVersionNotFoundException;
import com.affiliateos.backend.ai.application.AiExceptions.IdempotencyKeyConflictException;
import com.affiliateos.backend.ai.application.AiExceptions.InvalidAgentStateException;
import com.affiliateos.backend.ai.application.AiExceptions.InvalidAgentTaskStateException;
import com.affiliateos.backend.ai.domain.Agent;
import com.affiliateos.backend.ai.domain.AgentApproval;
import com.affiliateos.backend.ai.domain.AgentRun;
import com.affiliateos.backend.ai.domain.AgentRunStep;
import com.affiliateos.backend.ai.domain.AgentTask;
import com.affiliateos.backend.ai.domain.AgentTaskOutbox;
import com.affiliateos.backend.ai.domain.AgentVersion;
import com.affiliateos.backend.ai.infrastructure.AgentApprovalRepository;
import com.affiliateos.backend.ai.infrastructure.AgentRepository;
import com.affiliateos.backend.ai.infrastructure.AgentRunRepository;
import com.affiliateos.backend.ai.infrastructure.AgentRunStepRepository;
import com.affiliateos.backend.ai.infrastructure.AgentTaskOutboxRepository;
import com.affiliateos.backend.ai.infrastructure.AgentTaskRepository;
import com.affiliateos.backend.ai.infrastructure.AgentVersionRepository;
import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import jakarta.persistence.criteria.Predicate;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 4.8 task control (design §4.1 + §6): create with Idempotency-Key -> task +
 * agent_task_outbox(DISPATCH_RUN) in one transaction; list/detail; pause /
 * resume / cancel / retry with outbox events and audit. Actual dispatching is
 * the 4.8.3 worker's job; this service never calls Python or the model.
 */
@Service
public class AgentTaskService {

    private static final String RESOURCE_TASK = "AGENT_TASK";
    private static final int MAX_INPUT_BYTES = 64 * 1024;
    private static final int MAX_CONTEXT_BYTES = 32 * 1024;
    private static final int MAX_REASON = 500;

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;
    private final AgentRepository agentRepository;
    private final AgentVersionRepository agentVersionRepository;
    private final AgentTaskRepository taskRepository;
    private final AgentRunRepository runRepository;
    private final AgentRunStepRepository stepRepository;
    private final AgentTaskOutboxRepository outboxRepository;
    private final AgentApprovalRepository approvalRepository;

    public AgentTaskService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService,
            AgentRepository agentRepository,
            AgentVersionRepository agentVersionRepository,
            AgentTaskRepository taskRepository,
            AgentRunRepository runRepository,
            AgentRunStepRepository stepRepository,
            AgentTaskOutboxRepository outboxRepository,
            AgentApprovalRepository approvalRepository
    ) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
        this.agentRepository = agentRepository;
        this.agentVersionRepository = agentVersionRepository;
        this.taskRepository = taskRepository;
        this.runRepository = runRepository;
        this.stepRepository = stepRepository;
        this.outboxRepository = outboxRepository;
        this.approvalRepository = approvalRepository;
    }

    /** Creation request fields (validated here, not in the controller). */
    public record NewTask(
            UUID agentId,
            UUID agentVersionId,
            String title,
            Map<String, Object> input,
            Map<String, Object> context,
            Integer timeoutSeconds,
            Long maxTokens,
            BigDecimal maxCost,
            Integer priority,
            String triggerSource
    ) {
    }

    // ---------------------------------------------------------------- create

    @Transactional
    public AiViews.TaskCreated createTask(
            UUID workspaceId, UUID actorUserId, String idempotencyKey, NewTask request) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 128) {
            throw new AgentValidationException(
                    "Idempotency-Key header is required and must be between 1 and 128 characters.");
        }
        if (request.agentId() == null) {
            throw new AgentValidationException("agentId is required.");
        }
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, AiPermissions.RUN);

        Map<String, Object> input = request.input() == null ? Map.of() : request.input();
        Map<String, Object> context = request.context() == null ? Map.of() : request.context();
        String canonicalInput = JsonHashing.canonicalJson(input);
        String canonicalContext = JsonHashing.canonicalJson(context);
        if (canonicalInput.length() > MAX_INPUT_BYTES) {
            throw new AgentValidationException("input must be at most 64KB of canonical JSON.");
        }
        if (canonicalContext.length() > MAX_CONTEXT_BYTES) {
            throw new AgentValidationException("context must be at most 32KB of canonical JSON.");
        }
        String inputHash = JsonHashing.sha256Hex(canonicalInput + "|" + canonicalContext);

        AgentTask existing = taskRepository
                .findByWorkspaceIdAndIdempotencyKey(workspaceId, idempotencyKey)
                .orElse(null);
        if (existing != null) {
            if (!existing.getInputHash().equals(inputHash)
                    || !existing.getAgentId().equals(request.agentId())
                    || (request.agentVersionId() != null
                        && !existing.getAgentVersionId().equals(request.agentVersionId()))) {
                throw new IdempotencyKeyConflictException();
            }
            return new AiViews.TaskCreated(AiViews.TaskView.from(existing), false);
        }

        Agent agent = agentRepository.findByIdAndWorkspaceId(request.agentId(), workspaceId)
                .orElseThrow(AgentNotFoundException::new);
        if (agent.getStatus() == Agent.Status.ARCHIVED) {
            throw new AgentValidationException("The agent is archived and cannot accept new tasks.");
        }
        AgentVersion version = resolveVersion(agent, request.agentVersionId(), workspaceId);

        int timeoutSeconds = request.timeoutSeconds() == null
                ? version.getTimeoutSeconds() : request.timeoutSeconds();
        if (timeoutSeconds < 30 || timeoutSeconds > 3600) {
            throw new AgentValidationException("timeoutSeconds must be between 30 and 3600.");
        }
        if (timeoutSeconds > version.getTimeoutSeconds()) {
            throw new AgentValidationException("timeoutSeconds exceeds the agent version limit.");
        }
        Long maxTokens = request.maxTokens() == null ? version.getMaxTokens() : request.maxTokens();
        if (maxTokens != null && maxTokens <= 0) {
            throw new AgentValidationException("maxTokens must be > 0.");
        }
        if (maxTokens != null && version.getMaxTokens() != null && maxTokens > version.getMaxTokens()) {
            throw new AgentValidationException("maxTokens exceeds the agent version limit.");
        }
        BigDecimal maxCost = request.maxCost() == null ? version.getMaxCost() : request.maxCost();
        if (maxCost != null && maxCost.signum() < 0) {
            throw new AgentValidationException("maxCost cannot be negative.");
        }
        if (maxCost != null && version.getMaxCost() != null && maxCost.compareTo(version.getMaxCost()) > 0) {
            throw new AgentValidationException("maxCost exceeds the agent version limit.");
        }
        AgentTask.TriggerSource triggerSource = parseTriggerSource(request.triggerSource());
        int priority = request.priority() == null ? 0 : request.priority();

        Instant now = Instant.now();
        AgentTask task;
        try {
            task = AgentTask.create(
                    workspaceId, agent.getId(), version.getId(), request.title(), input, context, inputHash,
                    actorUserId, triggerSource, idempotencyKey, timeoutSeconds, maxTokens, maxCost, priority, now);
        } catch (IllegalArgumentException exception) {
            throw new AgentValidationException(exception.getMessage());
        }
        taskRepository.saveAndFlush(task);
        enqueue(task, AgentTaskOutbox.EventType.DISPATCH_RUN, null, now);
        auditLogService.recordSuccess(actorUserId, workspaceId, "AGENT_TASK_CREATED", RESOURCE_TASK,
                task.getId().toString(), AiAudit.metadata(
                        "agentId", agent.getId().toString(),
                        "agentVersionId", version.getId().toString(),
                        "triggerSource", triggerSource.name(),
                        "priority", task.getPriority()));
        return new AiViews.TaskCreated(AiViews.TaskView.from(task), true);
    }

    // ------------------------------------------------------------------ reads

    @Transactional(readOnly = true)
    public Page<AiViews.TaskView> listTasks(
            UUID workspaceId,
            UUID actorUserId,
            int page,
            int size,
            String status,
            UUID agentId,
            boolean requestedByMe,
            Instant createdFrom,
            Instant createdTo
    ) {
        authorizationService.requirePermission(actorUserId, workspaceId, AiPermissions.READ);
        AgentTask.Status parsedStatus = status == null || status.isBlank() ? null : parseTaskStatus(status);
        if (createdFrom != null && createdTo != null && createdTo.isBefore(createdFrom)) {
            throw new AgentValidationException("createdTo must not be before createdFrom.");
        }
        Pageable pageable = AgentQueryService.pageable(page, size);
        Specification<AgentTask> specification = (root, query, builder) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(builder.equal(root.get("workspaceId"), workspaceId));
            if (parsedStatus != null) {
                predicates.add(builder.equal(root.get("status"), parsedStatus));
            }
            if (agentId != null) {
                predicates.add(builder.equal(root.get("agentId"), agentId));
            }
            if (requestedByMe) {
                predicates.add(builder.equal(root.get("requestedBy"), actorUserId));
            }
            if (createdFrom != null) {
                predicates.add(builder.greaterThanOrEqualTo(root.get("createdAt"), createdFrom));
            }
            if (createdTo != null) {
                predicates.add(builder.lessThanOrEqualTo(root.get("createdAt"), createdTo));
            }
            return builder.and(predicates.toArray(Predicate[]::new));
        };
        return taskRepository.findAll(specification, pageable).map(AiViews.TaskView::from);
    }

    @Transactional(readOnly = true)
    public AiViews.TaskDetail getTask(UUID workspaceId, UUID actorUserId, UUID taskId) {
        authorizationService.requirePermission(actorUserId, workspaceId, AiPermissions.READ);
        AgentTask task = taskRepository.findByIdAndWorkspaceId(taskId, workspaceId)
                .orElseThrow(AgentTaskNotFoundException::new);
        List<AgentRun> runsAscending = runRepository
                .findByTaskIdAndWorkspaceIdOrderByAttemptAsc(taskId, workspaceId);
        List<AiViews.RunView> runs = new ArrayList<>();
        for (int index = runsAscending.size() - 1; index >= 0; index--) {
            runs.add(AiViews.RunView.from(runsAscending.get(index)));
        }
        AiViews.RunView latestRun = runs.isEmpty() ? null : runs.getFirst();
        return new AiViews.TaskDetail(AiViews.TaskView.from(task), task.getInput(), task.getContext(),
                latestRun, runs);
    }

    @Transactional(readOnly = true)
    public Page<AiViews.RunView> listRuns(
            UUID workspaceId, UUID actorUserId, UUID taskId, int page, int size) {
        authorizationService.requirePermission(actorUserId, workspaceId, AiPermissions.READ);
        taskRepository.findByIdAndWorkspaceId(taskId, workspaceId).orElseThrow(AgentTaskNotFoundException::new);
        if (page < 0 || size < 1 || size > 100) {
            throw new AgentValidationException("page must be >= 0 and size must be between 1 and 100.");
        }
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Order.desc("attempt")));
        return runRepository.findByTaskIdAndWorkspaceId(taskId, workspaceId, pageable)
                .map(AiViews.RunView::from);
    }

    @Transactional(readOnly = true)
    public AiViews.RunView getRun(UUID workspaceId, UUID actorUserId, UUID runId) {
        authorizationService.requirePermission(actorUserId, workspaceId, AiPermissions.READ);
        AgentRun run = runRepository.findByIdAndWorkspaceId(runId, workspaceId)
                .orElseThrow(AgentRunNotFoundException::new);
        return AiViews.RunView.from(run);
    }

    @Transactional(readOnly = true)
    public Page<AiViews.StepView> listSteps(
            UUID workspaceId, UUID actorUserId, UUID runId, int page, int size) {
        authorizationService.requirePermission(actorUserId, workspaceId, AiPermissions.READ);
        runRepository.findByIdAndWorkspaceId(runId, workspaceId).orElseThrow(AgentRunNotFoundException::new);
        if (page < 0 || size < 1 || size > 100) {
            throw new AgentValidationException("page must be >= 0 and size must be between 1 and 100.");
        }
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Order.asc("stepIndex")));
        Page<AgentRunStep> steps = stepRepository.findByRunIdAndWorkspaceId(runId, workspaceId, pageable);
        return steps.map(AiViews.StepView::from);
    }

    // ---------------------------------------------------------------- control

    @Transactional
    public AiViews.TaskView pauseTask(UUID workspaceId, UUID actorUserId, UUID taskId) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, AiPermissions.RUN);
        AgentTask task = lockTask(taskId, workspaceId);
        AgentTask.Status from = task.getStatus();
        Instant now = Instant.now();
        try {
            task.pause(now);
        } catch (IllegalStateException exception) {
            throw new InvalidAgentTaskStateException(exception.getMessage());
        }
        taskRepository.saveAndFlush(task);
        enqueue(task, AgentTaskOutbox.EventType.PAUSE_RUN, null, now);
        auditLogService.recordSuccess(actorUserId, workspaceId, "AGENT_TASK_PAUSED", RESOURCE_TASK,
                task.getId().toString(), AiAudit.metadata(
                        "statusFrom", from.name(), "statusTo", task.getStatus().name()));
        return AiViews.TaskView.from(task);
    }

    @Transactional
    public AiViews.TaskView resumeTask(UUID workspaceId, UUID actorUserId, UUID taskId) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, AiPermissions.RUN);
        AgentTask task = lockTask(taskId, workspaceId);
        AgentTask.Status from = task.getStatus();
        Instant now = Instant.now();
        try {
            task.resume(now);
        } catch (IllegalStateException exception) {
            throw new InvalidAgentTaskStateException(exception.getMessage());
        }
        taskRepository.saveAndFlush(task);
        enqueue(task, AgentTaskOutbox.EventType.RESUME_RUN, null, now);
        auditLogService.recordSuccess(actorUserId, workspaceId, "AGENT_TASK_RESUMED", RESOURCE_TASK,
                task.getId().toString(), AiAudit.metadata(
                        "statusFrom", from.name(), "statusTo", task.getStatus().name()));
        return AiViews.TaskView.from(task);
    }

    @Transactional
    public AiViews.TaskView cancelTask(
            UUID workspaceId, UUID actorUserId, UUID taskId, String reason) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, AiPermissions.RUN);
        AgentTask task = lockTask(taskId, workspaceId);
        if (task.getStatus() == AgentTask.Status.CANCELLED) {
            // Cancellation is idempotent: no second audit/outbox event.
            return AiViews.TaskView.from(task);
        }
        AgentTask.Status from = task.getStatus();
        Instant now = Instant.now();
        try {
            task.cancel(actorUserId, now);
        } catch (IllegalStateException exception) {
            throw new InvalidAgentTaskStateException(exception.getMessage());
        }
        taskRepository.saveAndFlush(task);
        if (from == AgentTask.Status.WAITING_APPROVAL && task.getFinalRunId() != null) {
            // Cancelling a task waiting for a tool-call approval also cancels the pending
            // approval and closes the waiting step (4.8.4; cooperative cancel semantics).
            cancelPendingRunApprovals(workspaceId, task.getFinalRunId(), now);
        }
        enqueue(task, AgentTaskOutbox.EventType.CANCEL_RUN, null, now);
        auditLogService.recordSuccess(actorUserId, workspaceId, "AGENT_TASK_CANCELLED", RESOURCE_TASK,
                task.getId().toString(), AiAudit.metadata(
                        "statusFrom", from.name(), "statusTo", task.getStatus().name(),
                        "reason", truncate(reason, MAX_REASON)));
        return AiViews.TaskView.from(task);
    }

    @Transactional
    public AiViews.TaskView retryTask(UUID workspaceId, UUID actorUserId, UUID taskId) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, AiPermissions.RUN);
        AgentTask task = lockTask(taskId, workspaceId);
        AgentTask.Status from = task.getStatus();
        Instant now = Instant.now();
        try {
            task.retry(now);
        } catch (IllegalStateException exception) {
            throw new InvalidAgentTaskStateException(exception.getMessage());
        }
        taskRepository.saveAndFlush(task);
        enqueue(task, AgentTaskOutbox.EventType.DISPATCH_RUN, null, now);
        auditLogService.recordSuccess(actorUserId, workspaceId, "AGENT_TASK_RETRIED", RESOURCE_TASK,
                task.getId().toString(), AiAudit.metadata(
                        "statusFrom", from.name(), "statusTo", task.getStatus().name()));
        return AiViews.TaskView.from(task);
    }

    // -------------------------------------------------------------- internals

    private AgentVersion resolveVersion(Agent agent, UUID agentVersionId, UUID workspaceId) {
        if (agentVersionId == null) {
            return agentVersionRepository
                    .findFirstByAgentIdAndStatusOrderByVersionDesc(agent.getId(), AgentVersion.Status.PUBLISHED)
                    .orElseThrow(() -> new InvalidAgentStateException(
                            "The agent has no PUBLISHED version."));
        }
        AgentVersion version = agentVersionRepository.findByIdAndWorkspaceId(agentVersionId, workspaceId)
                .orElseThrow(AgentVersionNotFoundException::new);
        if (!version.getAgentId().equals(agent.getId())) {
            throw new AgentVersionNotFoundException();
        }
        if (version.getStatus() != AgentVersion.Status.PUBLISHED) {
            throw new InvalidAgentStateException("The agent version must be PUBLISHED.");
        }
        return version;
    }

    private void cancelPendingRunApprovals(UUID workspaceId, UUID runId, Instant now) {
        for (AgentApproval approval : approvalRepository
                .findByWorkspaceIdAndTargetResourceTypeAndTargetResourceIdAndStatus(
                        workspaceId, "AGENT_RUN", runId, AgentApproval.Status.PENDING)) {
            try {
                approval.cancel(now);
                approvalRepository.saveAndFlush(approval);
            } catch (IllegalStateException ignored) {
                // Decided concurrently; the decision path owns the state transition.
            }
        }
        for (AgentRunStep step : stepRepository
                .findByRunIdAndWorkspaceIdAndStatus(runId, workspaceId, AgentRunStep.Status.WAITING)) {
            Map<String, Object> detail = new java.util.LinkedHashMap<>();
            detail.put("outcome", "TASK_CANCELLED");
            if (step.getCallId() != null) {
                detail.put("callId", step.getCallId());
            }
            step.complete(AgentRunStep.Status.DENIED, null, detail, "TASK_CANCELLED", now);
            stepRepository.saveAndFlush(step);
        }
    }

    private AgentTask lockTask(UUID taskId, UUID workspaceId) {
        return taskRepository.findByIdAndWorkspaceIdForUpdate(taskId, workspaceId)
                .orElseThrow(AgentTaskNotFoundException::new);
    }

    private void enqueue(AgentTask task, AgentTaskOutbox.EventType eventType, UUID runId, Instant now) {
        long sequence = outboxRepository.countByTaskId(task.getId()) + 1;
        String dedupeKey = JsonHashing.sha256Hex(
                task.getId() + "|" + eventType.name() + "|" + sequence);
        Map<String, Object> payload = Map.of(
                "taskId", task.getId().toString(),
                "eventType", eventType.name());
        outboxRepository.save(AgentTaskOutbox.create(
                task.getWorkspaceId(), task.getId(), runId, eventType, payload, dedupeKey, now));
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() <= maxLength ? trimmed : trimmed.substring(0, maxLength);
    }

    private static AgentTask.Status parseTaskStatus(String value) {
        try {
            return AgentTask.Status.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new AgentValidationException("status is invalid.");
        }
    }

    private static AgentTask.TriggerSource parseTriggerSource(String value) {
        if (value == null || value.isBlank()) {
            return AgentTask.TriggerSource.MANUAL;
        }
        try {
            return AgentTask.TriggerSource.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new AgentValidationException("triggerSource is invalid.");
        }
    }

    private void lockWorkspace(UUID workspaceId) {
        workspaceLookup.lockForUpdate(workspaceId).orElseThrow(WorkspaceAccessDeniedException::new);
    }
}
