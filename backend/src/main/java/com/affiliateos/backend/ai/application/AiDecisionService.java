package com.affiliateos.backend.ai.application;

import com.affiliateos.backend.ai.application.AiExceptions.AgentValidationException;
import com.affiliateos.backend.ai.application.AiExceptions.AiDecisionNotFoundException;
import com.affiliateos.backend.ai.application.AiExceptions.AiDecisionSelfApprovalException;
import com.affiliateos.backend.ai.application.AiExceptions.InvalidAiDecisionStateException;
import com.affiliateos.backend.ai.domain.AiDecision;
import com.affiliateos.backend.ai.domain.AiDecisionEvent;
import com.affiliateos.backend.ai.domain.OperationClass;
import com.affiliateos.backend.ai.domain.RiskLevel;
import com.affiliateos.backend.ai.infrastructure.AiDecisionEventRepository;
import com.affiliateos.backend.ai.infrastructure.AiDecisionRepository;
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

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * 4.8.7 Phase B Decision control (global AI decision model §5/§6; design
 * decisions of 2027-01-02): the Decision domain is ai:approve (OWNER/ADMIN)
 * only - ai:read never grants Decision access.
 *
 * Phase B scope: read/list (list omits analysis/expected impact/execution
 * result), business-history events, and record-level human acceptance or
 * rejection of a PROPOSED decision. Acceptance/rejection is a recorded human
 * decision only ("accepted (record only)"): NO approval row is created,
 * approvalStatus is not touched, NO execution/verification/evaluation runs, and
 * executionAuthorized stays false - status=APPROVED is NOT an execution
 * authorization (execution is gated only by an approved approval record + the
 * Phase C 6 pre-execution checks). The requester cannot accept or reject their
 * own decision (four-eyes); this control does not replace independent review by
 * an authorized approver. Read access to the Decision domain is ai:approve only
 * (ai:read never grants Decision access).
 */
@Service
public class AiDecisionService {

    private static final String RESOURCE_DECISION = "AI_DECISION";
    private static final int MAX_NOTE_LENGTH = 500;
    private static final Duration MAX_CREATED_RANGE = Duration.ofDays(366);

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;
    private final AiDecisionRepository decisionRepository;
    private final AiDecisionEventRepository eventRepository;
    private final AiMetrics metrics;

    public AiDecisionService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService,
            AiDecisionRepository decisionRepository,
            AiDecisionEventRepository eventRepository,
            AiMetrics metrics
    ) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
        this.decisionRepository = decisionRepository;
        this.eventRepository = eventRepository;
        this.metrics = metrics;
    }

    // ------------------------------------------------------------------ read

    @Transactional(readOnly = true)
    public Page<AiViews.DecisionSummary> listDecisions(
            UUID workspaceId,
            UUID actorUserId,
            int page,
            int size,
            String status,
            UUID agentId,
            String operationClass,
            String riskLevel,
            String actionType,
            String targetResourceType,
            Instant createdFrom,
            Instant createdTo
    ) {
        authorizationService.requirePermission(actorUserId, workspaceId, AiPermissions.APPROVE);
        AiDecision.Status parsedStatus = status == null || status.isBlank() ? null : parseStatus(status);
        OperationClass parsedClass = operationClass == null || operationClass.isBlank()
                ? null : parseOperationClass(operationClass);
        RiskLevel parsedRisk = riskLevel == null || riskLevel.isBlank() ? null : parseRiskLevel(riskLevel);
        String parsedActionType = actionType == null ? null : actionType.trim();
        if (parsedActionType != null && (parsedActionType.isEmpty() || parsedActionType.length() > 80)) {
            throw new AgentValidationException("actionType must be between 1 and 80 characters.");
        }
        String parsedTargetType = targetResourceType == null ? null : targetResourceType.trim();
        if (parsedTargetType != null && (parsedTargetType.isEmpty() || parsedTargetType.length() > 40)) {
            throw new AgentValidationException("targetResourceType must be between 1 and 40 characters.");
        }
        if (createdFrom != null && createdTo != null) {
            if (createdTo.isBefore(createdFrom)) {
                throw new AgentValidationException("createdTo must not be before createdFrom.");
            }
            if (createdTo.isAfter(createdFrom.plus(MAX_CREATED_RANGE))) {
                throw new AgentValidationException("created range must not exceed 366 days.");
            }
        }
        Pageable pageable = AgentQueryService.pageable(page, size);
        Specification<AiDecision> specification = (root, query, builder) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(builder.equal(root.get("workspaceId"), workspaceId));
            if (parsedStatus != null) {
                predicates.add(builder.equal(root.get("status"), parsedStatus));
            }
            if (agentId != null) {
                predicates.add(builder.equal(root.get("agentId"), agentId));
            }
            if (parsedClass != null) {
                predicates.add(builder.equal(root.get("operationClass"), parsedClass));
            }
            if (parsedRisk != null) {
                predicates.add(builder.equal(root.get("riskLevel"), parsedRisk));
            }
            if (parsedActionType != null) {
                predicates.add(builder.equal(
                        builder.function("jsonb_extract_path_text", String.class,
                                root.get("proposedAction"), builder.literal("action_type")),
                        parsedActionType));
            }
            if (parsedTargetType != null) {
                predicates.add(builder.equal(root.get("targetResourceType"), parsedTargetType));
            }
            if (createdFrom != null) {
                predicates.add(builder.greaterThanOrEqualTo(root.get("createdAt"), createdFrom));
            }
            if (createdTo != null) {
                predicates.add(builder.lessThanOrEqualTo(root.get("createdAt"), createdTo));
            }
            return builder.and(predicates.toArray(Predicate[]::new));
        };
        return decisionRepository.findAll(specification, pageable).map(AiViews.DecisionSummary::from);
    }

    @Transactional(readOnly = true)
    public AiViews.DecisionDetail getDecision(UUID workspaceId, UUID actorUserId, UUID decisionId) {
        authorizationService.requirePermission(actorUserId, workspaceId, AiPermissions.APPROVE);
        AiDecision decision = decisionRepository.findByIdAndWorkspaceId(decisionId, workspaceId)
                .orElseThrow(AiDecisionNotFoundException::new);
        return AiViews.DecisionDetail.from(decision);
    }

    @Transactional(readOnly = true)
    public Page<AiViews.DecisionEventView> listEvents(
            UUID workspaceId, UUID actorUserId, UUID decisionId, int page, int size) {
        authorizationService.requirePermission(actorUserId, workspaceId, AiPermissions.APPROVE);
        decisionRepository.findByIdAndWorkspaceId(decisionId, workspaceId)
                .orElseThrow(AiDecisionNotFoundException::new);
        if (page < 0 || size < 1 || size > 100) {
            throw new AgentValidationException("page must be >= 0 and size must be between 1 and 100.");
        }
        Pageable pageable = PageRequest.of(page, size,
                Sort.by(Sort.Order.asc("createdAt"), Sort.Order.asc("id")));
        return eventRepository
                .findByDecisionIdAndWorkspaceIdOrderByCreatedAtAsc(decisionId, workspaceId, pageable)
                .map(AiViews.DecisionEventView::from);
    }

    // ------------------------------------------------- accept / reject (record)

    @Transactional
    public AiViews.DecisionDetail accept(UUID workspaceId, UUID actorUserId, UUID decisionId, String note) {
        return decide(workspaceId, actorUserId, decisionId, note, true);
    }

    @Transactional
    public AiViews.DecisionDetail reject(UUID workspaceId, UUID actorUserId, UUID decisionId, String note) {
        return decide(workspaceId, actorUserId, decisionId, note, false);
    }

    private AiViews.DecisionDetail decide(
            UUID workspaceId, UUID actorUserId, UUID decisionId, String note, boolean accept) {
        workspaceLookup.lockForUpdate(workspaceId).orElseThrow(WorkspaceAccessDeniedException::new);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, AiPermissions.APPROVE);
        AiDecision decision = decisionRepository.findByIdAndWorkspaceIdForUpdate(decisionId, workspaceId)
                .orElseThrow(AiDecisionNotFoundException::new);
        String trimmedNote = note == null ? null : note.trim();
        if (trimmedNote != null && trimmedNote.isEmpty()) {
            trimmedNote = null;
        }
        if (trimmedNote != null && trimmedNote.length() > MAX_NOTE_LENGTH) {
            throw new AgentValidationException("note must be at most 500 characters.");
        }
        if (actorUserId.equals(decision.getActorUserId())) {
            throw new AiDecisionSelfApprovalException();
        }
        AiDecision.Status from = decision.getStatus();
        if (accept && from == AiDecision.Status.APPROVED) {
            return AiViews.DecisionDetail.from(decision); // idempotent: already recorded as accepted
        }
        if (!accept && from == AiDecision.Status.REJECTED) {
            return AiViews.DecisionDetail.from(decision); // idempotent: already recorded as rejected
        }
        Instant now = Instant.now();
        try {
            if (accept) {
                decision.recordAcceptance(now);
            } else {
                decision.recordRejection(now);
            }
        } catch (IllegalStateException exception) {
            throw new InvalidAiDecisionStateException();
        }
        decisionRepository.saveAndFlush(decision);
        eventRepository.save(AiDecisionEvent.append(
                workspaceId, decisionId, AiDecisionEvent.EventType.COMMENT, from, decision.getStatus(),
                AiDecisionEvent.ActorType.USER, actorUserId,
                AiAudit.metadata(
                        "kind", accept ? "PHASE_B_ACCEPTANCE" : "PHASE_B_REJECTION",
                        "notePresent", trimmedNote != null,
                        "trigger", "HUMAN"),
                now));
        auditLogService.recordSuccess(actorUserId, workspaceId,
                accept ? "AI_DECISION_ACCEPTED" : "AI_DECISION_REJECTED",
                RESOURCE_DECISION, decisionId.toString(),
                AiAudit.metadata(
                        "decisionId", decisionId.toString(),
                        "actionType", actionTypeOf(decision),
                        "operationClass", decision.getOperationClass().name(),
                        "riskLevel", decision.getRiskLevel().name(),
                        "approvalRequirement", decision.getApprovalRequirement().name(),
                        "statusFrom", from.name(),
                        "statusTo", decision.getStatus().name(),
                        "policyVersion", decision.getPolicyVersion(),
                        "recordOnly", true,
                        "executionAuthorized", decision.isExecutionAuthorized(),
                        "trigger", "HUMAN"));
        metrics.decision(accept ? "ACCEPTED" : "HUMAN_REJECTED");
        return AiViews.DecisionDetail.from(decision);
    }

    // ---------------------------------------------------------------- helpers

    private static String actionTypeOf(AiDecision decision) {
        Object value = decision.getProposedAction() == null ? null
                : decision.getProposedAction().get("action_type");
        return value == null ? null : value.toString();
    }

    private static AiDecision.Status parseStatus(String value) {
        try {
            return AiDecision.Status.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new AgentValidationException("status is invalid.");
        }
    }

    private static OperationClass parseOperationClass(String value) {
        try {
            return OperationClass.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new AgentValidationException("operationClass is invalid.");
        }
    }

    private static RiskLevel parseRiskLevel(String value) {
        try {
            return RiskLevel.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new AgentValidationException("riskLevel is invalid.");
        }
    }
}
