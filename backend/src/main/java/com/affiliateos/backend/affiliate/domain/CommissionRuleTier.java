package com.affiliateos.backend.affiliate.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "commission_rule_tiers")
public class CommissionRuleTier {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "rule_id", nullable = false, updatable = false)
    private UUID ruleId;

    @Column(name = "tier_order", nullable = false)
    private int tierOrder;

    @Column(name = "from_amount", nullable = false, precision = 18, scale = 6)
    private BigDecimal fromAmount;

    @Column(name = "to_amount", precision = 18, scale = 6)
    private BigDecimal toAmount;

    @Column(nullable = false, precision = 9, scale = 6)
    private BigDecimal rate;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CommissionRuleTier() {
    }

    public static CommissionRuleTier create(
            UUID workspaceId,
            UUID ruleId,
            int tierOrder,
            BigDecimal fromAmount,
            BigDecimal toAmount,
            BigDecimal rate
    ) {
        if (tierOrder < 0) {
            throw new IllegalArgumentException("tierOrder must be >= 0");
        }
        Objects.requireNonNull(fromAmount, "fromAmount cannot be null");
        if (fromAmount.signum() < 0 || fromAmount.scale() > 6) {
            throw new IllegalArgumentException("fromAmount must be >= 0 with at most 6 decimal places");
        }
        if (toAmount != null) {
            if (toAmount.scale() > 6) {
                throw new IllegalArgumentException("toAmount must have at most 6 decimal places");
            }
            if (toAmount.compareTo(fromAmount) <= 0) {
                throw new IllegalArgumentException("toAmount must be greater than fromAmount");
            }
        }
        Objects.requireNonNull(rate, "rate cannot be null");
        if (rate.scale() > 6) {
            throw new IllegalArgumentException("rate must have at most 6 decimal places");
        }
        if (rate.signum() <= 0 || rate.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException("rate must be in (0, 100]");
        }

        CommissionRuleTier tier = new CommissionRuleTier();
        tier.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        tier.ruleId = Objects.requireNonNull(ruleId, "ruleId cannot be null");
        tier.tierOrder = tierOrder;
        tier.fromAmount = fromAmount;
        tier.toAmount = toAmount;
        tier.rate = rate;
        return tier;
    }

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public UUID getRuleId() {
        return ruleId;
    }

    public int getTierOrder() {
        return tierOrder;
    }

    public BigDecimal getFromAmount() {
        return fromAmount;
    }

    public BigDecimal getToAmount() {
        return toAmount;
    }

    public BigDecimal getRate() {
        return rate;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
