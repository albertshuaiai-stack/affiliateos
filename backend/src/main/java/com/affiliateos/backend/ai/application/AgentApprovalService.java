package com.affiliateos.backend.ai.application;

import com.affiliateos.backend.ai.application.AiExceptions.AgentApprovalNotAvailableException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentApprovalNotFoundException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentRunNotFoundException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentTaskNotFoundException;
import com.affiliateos.backend.ai.application.AiExceptions.AgentValidationException;
import com.affiliateos.backend.ai.domain.AgentApproval;
import com.affiliateos.backend.ai.domain.AgentRun;
import com.affiliateos.backend.ai.domain.AgentTask;
import com.affiliateos.backend.ai.domain.AiDecision;
import com.affiliateos.backend.ai.infrastructure.AgentApprovalRepository;
import com.affiliateos.backend.ai.infrastructure.AgentRunRepository;
import com.affiliateos.backend.ai.infrastructure.AgentTaskRepository;
import com.affiliateos.backend.ai.infrastructure.AiDecisionRepository;
import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import jakarta.persistence.criteria.Predicate;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * 4.8 approval control (design §4.1 / P0-05 §3): the whole approval surface is
 * part of the Decision domain and therefore requires ai:approve (OWNER/ADMIN)
 * for list, detail, approve and reject (4.8 §4.1 P0-04/P0-05 revision;
 * ai:read does not grant Decision-domain access). Default no self-approval;
 * expiry is checked at decision time; a decision-bound approval keeps the
 * Decision in sync. One-time consumption (CONSUMED) and the 6 execution checks
 * belong to the 4.8.7 DecisionExecutionService.
 */
@Service
public class AgentApprovalService {

    private static final String RESOURCE_APPROVAL = "AGENT_APPROVAL";

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;
    private final AgentApprovalRepository approvalRepository;
    private final AiDecisionRepository decisionRepository;
    private final AgentTaskRepository taskRepository;
    private final AgentRunRepository runRepository;

    public AgentApprovalService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService,
            AgentApprovalRepository approvalRepository,
            AiDecisionRepository decisionRepository,
            AgentTaskRepository taskRepository,
            AgentRunRepository runRepository
    ) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
        this.approvalRepository = approvalRepository;
        this.decisionRepository = decisionRepository;
        this.taskRepository = taskRepository;
        this.runRepository = runRepository;
    }

    @Transactional(readOnly = true)
    public Page<AiViews.ApprovalView> listApprovals(
            UUID workspaceId, UUID actorUserId, int page, int size, String status) {
        authorizationService.requirePermission(actorUserId, workspaceId, AiPermissions.APPROVE);
        AgentApproval.Status parsedStatus = parseStatus(status);
        Pageable pageable = AgentQueryService.pageable(page, size);
        Specification<AgentApproval> specification = (root, query, builder) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(builder.equal(root.get("workspaceId"), workspaceId));
            if (parsedStatus != null) {
                predicates.add(builder.equal(root.get("status"), parsedStatus));
            }
            return builder.and(predicates.toArray(Predicate[]::new));
        };
        return approvalRepository.findAll(specification, pageable).map(AiViews.ApprovalView::from);
    }

    @Transactional(readOnly = true)
    public AiViews.ApprovalView getApproval(UUID workspaceId, UUID actorUserId, UUID approvalId) {
        authorizationService.requirePermission(actorUserId, workspaceId, AiPermissions.APPROVE);
        AgentApproval approval = approvalRepository.findByIdAndWorkspaceId(approvalId, workspaceId)
                .orElseThrow(AgentApprovalNotFoundException::new);
        return AiViews.ApprovalView.from(approval);
    }

    @Transactional
    public AiViews.ApprovalView approve(
            UUID workspaceId, UUID actorUserId, UUID approvalId, String comment) {
        return decide(workspaceId, actorUserId, approvalId, comment, true);
    }

    @Transactional
    public AiViews.ApprovalView reject(
            UUID workspaceId, UUID actorUserId, UUID approvalId, String comment) {
        return decide(workspaceId, actorUserId, approvalId, comment, false);
    }

    private AiViews.ApprovalView decide(
            UUID workspaceId, UUID actorUserId, UUID approvalId, String comment, boolean approve) {
        workspaceLookup.lockForUpdate(workspaceId).orElseThrow(WorkspaceAccessDeniedException::new);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, AiPermissions.APPROVE);
        AgentApproval probe = approvalRepository.findByIdAndWorkspaceId(approvalId, workspaceId)
                .orElseThrow(AgentApprovalNotFoundException::new);
        // Run tool-call approvals (4.8.4) follow the lock order Workspace -> Task -> Run -> Approval.
        AgentTask boundTask = null;
        AgentRun boundRun = null;
        if (isRunBound(probe)) {
            boundRun = runRepository.findByIdAndWorkspaceId(probe.getTargetResourceId(), workspaceId)
                    .orElseThrow(() -> AgentApprovalNotAvailableException.notAvailable(
                            "The run bound to this approval was not found."));
            boundTask = taskRepository.findByIdAndWorkspaceIdForUpdate(boundRun.getTaskId(), workspaceId)
                    .orElseThrow(AgentTaskNotFoundException::new);
            boundRun = runRepository.findByIdAndWorkspaceIdForUpdate(boundRun.getId(), workspaceId)
                    .orElseThrow(AgentRunNotFoundException::new);
        }
        AgentApproval approval = approvalRepository.findByIdAndWorkspaceIdForUpdate(approvalId, workspaceId)
                .orElseThrow(AgentApprovalNotFoundException::new);
        Instant now = Instant.now();
        if (approval.getStatus() != AgentApproval.Status.PENDING) {
            throw AgentApprovalNotAvailableException.notAvailable(
                    "Only an approval in status PENDING can be decided.");
        }
        if (approval.isExpired(now)) {
            throw AgentApprovalNotAvailableException.expired();
        }
        if (boundTask != null && boundTask.getStatus() != AgentTask.Status.WAITING_APPROVAL) {
            throw AgentApprovalNotAvailableException.notAvailable(
                    "The task is no longer waiting for this approval.");
        }
        try {
            if (approve) {
                approval.approve(actorUserId, comment, now);
            } else {
                approval.reject(actorUserId, comment, now);
            }
        } catch (IllegalArgumentException | IllegalStateException exception) {
            throw AgentApprovalNotAvailableException.notAvailable(exception.getMessage());
        }

        if (approval.getDecisionId() != null) {
            AiDecision decision = decisionRepository
                    .findByIdAndWorkspaceIdForUpdate(approval.getDecisionId(), workspaceId)
                    .orElseThrow(() -> AgentApprovalNotAvailableException.notAvailable(
                            "The decision bound to this approval was not found."));
            if (decision.getApprovalId() != null && !decision.getApprovalId().equals(approval.getId())) {
                throw AgentApprovalNotAvailableException.notAvailable(
                        "The approval is not the active approval of the bound decision.");
            }
            try {
                if (approve) {
                    decision.approve(now);
                } else {
                    decision.reject(now);
                }
            } catch (IllegalStateException exception) {
                throw AgentApprovalNotAvailableException.notAvailable(exception.getMessage());
            }
            decisionRepository.save(decision);
        }

        if (boundTask != null) {
            // Approve or reject: the task goes back to RUNNING so the runtime can retry the
            // tool call (approved) or finish the run (rejected); the final state comes from the callback.
            boundTask.resumeFromApproval(now);
            taskRepository.saveAndFlush(boundTask);
        }

        approvalRepository.saveAndFlush(approval);
        auditLogService.recordSuccess(actorUserId, workspaceId,
                approve ? "AGENT_APPROVAL_APPROVED" : "AGENT_APPROVAL_REJECTED",
                RESOURCE_APPROVAL, approval.getId().toString(),
                AiAudit.metadata(
                        "actionType", approval.getActionType(),
                        "toolCode", approval.getToolCode(),
                        "decidedBy", actorUserId.toString(),
                        "expiresAt", approval.getExpiresAt().toString(),
                        "taskId", boundTask == null ? null : boundTask.getId().toString(),
                        "runId", boundRun == null ? null : boundRun.getId().toString()));
        return AiViews.ApprovalView.from(approval);
    }

    /** True for approvals requested by a run tool call (bound to a step / run, no Decision). */
    private static boolean isRunBound(AgentApproval approval) {
        return approval.getDecisionId() == null && approval.getStepId() != null
                && "AGENT_RUN".equals(approval.getTargetResourceType())
                && approval.getTargetResourceId() != null;
    }

    private static AgentApproval.Status parseStatus(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return AgentApproval.Status.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new AgentValidationException("status is invalid.");
        }
    }
}
