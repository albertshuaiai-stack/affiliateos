package com.affiliateos.backend.affiliate.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

@Entity
@Table(name = "commission_rules")
public class CommissionRule {

    private static final Pattern CURRENCY_PATTERN = Pattern.compile("^[A-Z]{3}$");

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "offer_id", nullable = false, updatable = false)
    private UUID offerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "rule_type", nullable = false, length = 30)
    private CommissionRuleType ruleType;

    @Column(precision = 9, scale = 6)
    private BigDecimal rate;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "effective_from", nullable = false)
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CommissionRuleStatus status = CommissionRuleStatus.ACTIVE;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AffiliateSourceType source = AffiliateSourceType.MANUAL;

    @Column(name = "external_rule_id", length = 255)
    private String externalRuleId;

    @Column(nullable = false)
    private int version = 1;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "platform_payload", nullable = false)
    private Map<String, Object> platformPayload = new LinkedHashMap<>();

    @Column(name = "platform_schema_version", length = 20)
    private String platformSchemaVersion;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CommissionRule() {
    }

    public static CommissionRule create(
            UUID workspaceId,
            UUID offerId,
            CommissionRuleType ruleType,
            BigDecimal rate,
            String currency,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            String externalRuleId,
            Map<String, Object> platformPayload,
            String platformSchemaVersion,
            UUID createdBy
    ) {
        CommissionRule rule = new CommissionRule();
        rule.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        rule.offerId = Objects.requireNonNull(offerId, "offerId cannot be null");
        rule.ruleType = Objects.requireNonNull(ruleType, "ruleType cannot be null");
        validateRate(ruleType, rate);
        rule.rate = rate;

        String normalizedCurrency = AffiliateNetwork.requireText(currency, "Rule currency")
                .trim()
                .toUpperCase(Locale.ROOT);
        if (!CURRENCY_PATTERN.matcher(normalizedCurrency).matches()) {
            throw new IllegalArgumentException("Rule currency must be an ISO-4217 code");
        }
        rule.currency = normalizedCurrency;
        rule.effectiveFrom = Objects.requireNonNull(effectiveFrom, "effectiveFrom cannot be null");
        if (effectiveTo != null && effectiveTo.isBefore(effectiveFrom)) {
            throw new IllegalArgumentException("effectiveTo must not be before effectiveFrom");
        }
        rule.effectiveTo = effectiveTo;
        rule.externalRuleId = AffiliateNetwork.trimToNull(externalRuleId);
        rule.platformPayload = platformPayload == null ? new LinkedHashMap<>() : new LinkedHashMap<>(platformPayload);
        rule.platformSchemaVersion = AffiliateNetwork.trimToNull(platformSchemaVersion);
        rule.createdBy = createdBy;
        rule.status = CommissionRuleStatus.ACTIVE;
        rule.source = AffiliateSourceType.MANUAL;
        rule.version = 1;
        return rule;
    }

    private static void validateRate(CommissionRuleType ruleType, BigDecimal rate) {
        if (ruleType == CommissionRuleType.TIERED_PERCENTAGE) {
            if (rate != null) {
                throw new IllegalArgumentException("TIERED_PERCENTAGE rules must not define a rate");
            }
            return;
        }
        if (rate == null) {
            throw new IllegalArgumentException(ruleType + " rules require a rate");
        }
        if (rate.scale() > 6) {
            throw new IllegalArgumentException("Rate must have at most 6 decimal places");
        }
        if (rate.signum() <= 0) {
            throw new IllegalArgumentException("Rate must be greater than 0");
        }
        if (ruleType == CommissionRuleType.PERCENTAGE && rate.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException("PERCENTAGE rate must not exceed 100");
        }
        if (ruleType == CommissionRuleType.FIXED_AMOUNT && rate.compareTo(new BigDecimal("999.999999")) > 0) {
            throw new IllegalArgumentException("FIXED_AMOUNT rate must not exceed 999.999999");
        }
    }

    public void updateDefinition(
            CommissionRuleType newRuleType,
            BigDecimal newRate,
            String newCurrency,
            LocalDate newEffectiveFrom,
            LocalDate newEffectiveTo,
            String newExternalRuleId,
            Map<String, Object> newPlatformPayload,
            String newPlatformSchemaVersion
    ) {
        Objects.requireNonNull(newRuleType, "ruleType cannot be null");
        validateRate(newRuleType, newRate);
        String normalizedCurrency = AffiliateNetwork.requireText(newCurrency, "Rule currency")
                .trim()
                .toUpperCase(Locale.ROOT);
        if (!CURRENCY_PATTERN.matcher(normalizedCurrency).matches()) {
            throw new IllegalArgumentException("Rule currency must be an ISO-4217 code");
        }
        Objects.requireNonNull(newEffectiveFrom, "effectiveFrom cannot be null");
        if (newEffectiveTo != null && newEffectiveTo.isBefore(newEffectiveFrom)) {
            throw new IllegalArgumentException("effectiveTo must not be before effectiveFrom");
        }
        this.ruleType = newRuleType;
        this.rate = newRate;
        this.currency = normalizedCurrency;
        this.effectiveFrom = newEffectiveFrom;
        this.effectiveTo = newEffectiveTo;
        this.externalRuleId = AffiliateNetwork.trimToNull(newExternalRuleId);
        this.platformPayload = newPlatformPayload == null ? new LinkedHashMap<>() : new LinkedHashMap<>(newPlatformPayload);
        this.platformSchemaVersion = AffiliateNetwork.trimToNull(newPlatformSchemaVersion);
        this.version = this.version + 1;
    }

    public void archive() {
        if (this.status == CommissionRuleStatus.ARCHIVED) {
            throw new IllegalStateException("Commission rule is already archived");
        }
        this.status = CommissionRuleStatus.ARCHIVED;
    }

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
        if (status == null) {
            status = CommissionRuleStatus.ACTIVE;
        }
        if (source == null) {
            source = AffiliateSourceType.MANUAL;
        }
        if (version < 1) {
            version = 1;
        }
        if (platformPayload == null) {
            platformPayload = new LinkedHashMap<>();
        }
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

    public UUID getOfferId() {
        return offerId;
    }

    public CommissionRuleType getRuleType() {
        return ruleType;
    }

    public BigDecimal getRate() {
        return rate;
    }

    public String getCurrency() {
        return currency;
    }

    public LocalDate getEffectiveFrom() {
        return effectiveFrom;
    }

    public LocalDate getEffectiveTo() {
        return effectiveTo;
    }

    public CommissionRuleStatus getStatus() {
        return status;
    }

    public AffiliateSourceType getSource() {
        return source;
    }

    public String getExternalRuleId() {
        return externalRuleId;
    }

    public int getVersion() {
        return version;
    }

    public Map<String, Object> getPlatformPayload() {
        return platformPayload == null ? null : new LinkedHashMap<>(platformPayload);
    }

    public String getPlatformSchemaVersion() {
        return platformSchemaVersion;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
