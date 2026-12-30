package com.affiliateos.backend.ai.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Global action policy registry (approval policy §2.3; owned by 4.8, no
 * workspace_id). Classification is always computed server-side from this
 * registry; model/requester supplied risk or approval fields are ignored.
 */
@Entity
@Table(name = "action_policies")
public class ActionPolicy {

    public enum Status {
        ACTIVE, DISABLED
    }

    @Id
    @Column(name = "action_type", length = 80)
    private String actionType;

    @Column(nullable = false, length = 20)
    private String module;

    @Enumerated(EnumType.STRING)
    @Column(name = "operation_class", nullable = false, length = 20)
    private OperationClass operationClass;

    @Column(name = "requires_approval", nullable = false)
    private boolean requiresApproval;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "approver_roles", nullable = false)
    private List<String> approverRoles = new ArrayList<>();

    @Column(nullable = false)
    private boolean financial;

    @Column(name = "budget_implied", nullable = false)
    private boolean budgetImplied;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "max_autonomy")
    private Map<String, Object> maxAutonomy;

    @Column(name = "requires_budget_check", nullable = false)
    private boolean requiresBudgetCheck;

    @Column(nullable = false)
    private boolean reversible = true;

    @Column(name = "tool_code", length = 100)
    private String toolCode;

    @Column(name = "policy_version", nullable = false, length = 20)
    private String policyVersion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.ACTIVE;

    @Column(length = 500)
    private String description;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ActionPolicy() {
    }

    public String getActionType() {
        return actionType;
    }

    public String getModule() {
        return module;
    }

    public OperationClass getOperationClass() {
        return operationClass;
    }

    public boolean isRequiresApproval() {
        return requiresApproval;
    }

    public List<String> getApproverRoles() {
        return approverRoles == null ? null : new ArrayList<>(approverRoles);
    }

    public boolean isFinancial() {
        return financial;
    }

    public boolean isBudgetImplied() {
        return budgetImplied;
    }

    public Map<String, Object> getMaxAutonomy() {
        return maxAutonomy == null ? null : new LinkedHashMap<>(maxAutonomy);
    }

    public boolean isRequiresBudgetCheck() {
        return requiresBudgetCheck;
    }

    public boolean isReversible() {
        return reversible;
    }

    public String getToolCode() {
        return toolCode;
    }

    public String getPolicyVersion() {
        return policyVersion;
    }

    public Status getStatus() {
        return status;
    }

    public String getDescription() {
        return description;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
