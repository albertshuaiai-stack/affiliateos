package com.affiliateos.backend.ai.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Append-only Decision business history (P1-09). Distinct from audit_logs
 * (management actions) and agent_run_steps (AI trace). detail is a redacted
 * summary only - no model text, secrets or payload originals.
 */
@Entity
@Table(name = "ai_decision_events")
public class AiDecisionEvent {

    public enum EventType {
        CREATED, POLICY_REJECTED, APPROVAL_REQUESTED, APPROVAL_APPROVED, APPROVAL_REJECTED,
        APPROVAL_EXPIRED, CANCELLED, SUPERSEDED, EXECUTION_STARTED, EXECUTION_SUCCEEDED,
        EXECUTION_FAILED, RECHECK_FAILED, VERIFIED, VERIFY_FAILED, EVALUATED, COMMENT
    }

    public enum ActorType {
        USER, SYSTEM, AGENT
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "decision_id", nullable = false, updatable = false)
    private UUID decisionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 40, updatable = false)
    private EventType eventType;

    @Column(name = "from_status", length = 20, updatable = false)
    private String fromStatus;

    @Column(name = "to_status", length = 20, updatable = false)
    private String toStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "actor_type", nullable = false, length = 10, updatable = false)
    private ActorType actorType;

    @Column(name = "actor_id", updatable = false)
    private UUID actorId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(updatable = false)
    private Map<String, Object> detail;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected AiDecisionEvent() {
    }

    public static AiDecisionEvent append(
            UUID workspaceId,
            UUID decisionId,
            EventType eventType,
            AiDecision.Status fromStatus,
            AiDecision.Status toStatus,
            ActorType actorType,
            UUID actorId,
            Map<String, Object> detail,
            Instant now
    ) {
        AiDecisionEvent event = new AiDecisionEvent();
        event.workspaceId = DomainChecks.requireId(workspaceId, "workspaceId");
        event.decisionId = DomainChecks.requireId(decisionId, "decisionId");
        event.eventType = eventType == null ? EventType.COMMENT : eventType;
        event.fromStatus = fromStatus == null ? null : fromStatus.name();
        event.toStatus = toStatus == null ? null : toStatus.name();
        event.actorType = actorType == null ? ActorType.SYSTEM : actorType;
        event.actorId = actorId;
        event.detail = detail == null ? null : new LinkedHashMap<>(detail);
        event.createdAt = now;
        return event;
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public UUID getDecisionId() {
        return decisionId;
    }

    public EventType getEventType() {
        return eventType;
    }

    public String getFromStatus() {
        return fromStatus;
    }

    public String getToStatus() {
        return toStatus;
    }

    public ActorType getActorType() {
        return actorType;
    }

    public UUID getActorId() {
        return actorId;
    }

    public Map<String, Object> getDetail() {
        return detail == null ? null : new LinkedHashMap<>(detail);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
