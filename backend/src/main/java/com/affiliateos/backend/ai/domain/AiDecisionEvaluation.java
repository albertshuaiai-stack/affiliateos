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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Append-only evaluation record (P0-04 §4.5; multiple rounds allowed).
 * actualPerformance must carry asOf and formulaVersion (service-validated).
 */
@Entity
@Table(name = "ai_decision_evaluations")
public class AiDecisionEvaluation {

    public enum EvaluationType {
        INITIAL, FOLLOW_UP, HUMAN_OVERRIDE
    }

    public enum Status {
        EVALUATED, INCONCLUSIVE, PENDING_DATA, FAILED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "decision_id", nullable = false, updatable = false)
    private UUID decisionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "evaluation_type", nullable = false, length = 20, updatable = false)
    private EvaluationType evaluationType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private Status status;

    @Column(name = "evaluation_method", nullable = false, length = 40, updatable = false)
    private String evaluationMethod;

    @Column(name = "method_version", nullable = false, length = 20, updatable = false)
    private String methodVersion;

    @Column(name = "window_from", nullable = false, updatable = false)
    private LocalDate windowFrom;

    @Column(name = "window_to", nullable = false, updatable = false)
    private LocalDate windowTo;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(updatable = false)
    private Map<String, Object> baseline;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "actual_performance", nullable = false, updatable = false)
    private Map<String, Object> actualPerformance;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "evaluation_result", nullable = false, updatable = false)
    private Map<String, Object> evaluationResult;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "data_refs", updatable = false)
    private List<Map<String, Object>> dataRefs;

    @Column(name = "evaluated_by", updatable = false)
    private UUID evaluatedBy;

    @Column(name = "evaluated_at", nullable = false, updatable = false)
    private Instant evaluatedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected AiDecisionEvaluation() {
    }

    public static AiDecisionEvaluation create(
            UUID workspaceId,
            UUID decisionId,
            EvaluationType evaluationType,
            Status status,
            String evaluationMethod,
            String methodVersion,
            LocalDate windowFrom,
            LocalDate windowTo,
            Map<String, Object> baseline,
            Map<String, Object> actualPerformance,
            Map<String, Object> evaluationResult,
            List<Map<String, Object>> dataRefs,
            UUID evaluatedBy,
            Instant evaluatedAt,
            Instant now
    ) {
        if (windowFrom == null || windowTo == null || windowTo.isBefore(windowFrom)) {
            throw new IllegalArgumentException("evaluation window is invalid");
        }
        if (actualPerformance == null || evaluationResult == null) {
            throw new IllegalArgumentException("actualPerformance and evaluationResult are required");
        }
        AiDecisionEvaluation evaluation = new AiDecisionEvaluation();
        evaluation.workspaceId = DomainChecks.requireId(workspaceId, "workspaceId");
        evaluation.decisionId = DomainChecks.requireId(decisionId, "decisionId");
        evaluation.evaluationType = evaluationType == null ? EvaluationType.INITIAL : evaluationType;
        evaluation.status = status == null ? Status.EVALUATED : status;
        evaluation.evaluationMethod = DomainChecks.requireText(evaluationMethod, 40, "evaluationMethod");
        evaluation.methodVersion = DomainChecks.requireText(methodVersion, 20, "methodVersion");
        evaluation.windowFrom = windowFrom;
        evaluation.windowTo = windowTo;
        evaluation.baseline = baseline == null ? null : new LinkedHashMap<>(baseline);
        evaluation.actualPerformance = new LinkedHashMap<>(actualPerformance);
        evaluation.evaluationResult = new LinkedHashMap<>(evaluationResult);
        evaluation.dataRefs = dataRefs == null ? null : new ArrayList<>(dataRefs);
        evaluation.evaluatedBy = evaluatedBy;
        evaluation.evaluatedAt = evaluatedAt;
        evaluation.createdAt = now;
        return evaluation;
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

    public EvaluationType getEvaluationType() {
        return evaluationType;
    }

    public Status getStatus() {
        return status;
    }

    public String getEvaluationMethod() {
        return evaluationMethod;
    }

    public String getMethodVersion() {
        return methodVersion;
    }

    public LocalDate getWindowFrom() {
        return windowFrom;
    }

    public LocalDate getWindowTo() {
        return windowTo;
    }

    public Map<String, Object> getBaseline() {
        return baseline == null ? null : new LinkedHashMap<>(baseline);
    }

    public Map<String, Object> getActualPerformance() {
        return actualPerformance == null ? null : new LinkedHashMap<>(actualPerformance);
    }

    public Map<String, Object> getEvaluationResult() {
        return evaluationResult == null ? null : new LinkedHashMap<>(evaluationResult);
    }

    public List<Map<String, Object>> getDataRefs() {
        return dataRefs == null ? null : new ArrayList<>(dataRefs);
    }

    public UUID getEvaluatedBy() {
        return evaluatedBy;
    }

    public Instant getEvaluatedAt() {
        return evaluatedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
