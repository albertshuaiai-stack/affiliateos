package com.affiliateos.backend.campaign.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Entity
@Table(name = "campaigns")
public class Campaign {

    private static final Pattern CODE = Pattern.compile("^[a-z0-9][a-z0-9_-]*$");
    private static final Pattern COUNTRY = Pattern.compile("^[A-Z]{2}$");
    private static final Pattern CURRENCY = Pattern.compile("^[A-Z]{3}$");
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("1000000000000");
    private static final Map<CampaignStatus, Set<CampaignStatus>> ALLOWED = Map.of(
            CampaignStatus.DRAFT, Set.of(CampaignStatus.ARCHIVED),
            CampaignStatus.ACTIVE, Set.of(CampaignStatus.PAUSED, CampaignStatus.COMPLETED, CampaignStatus.ARCHIVED),
            CampaignStatus.PAUSED, Set.of(CampaignStatus.ACTIVE, CampaignStatus.COMPLETED, CampaignStatus.ARCHIVED),
            CampaignStatus.COMPLETED, Set.of(CampaignStatus.ARCHIVED),
            CampaignStatus.ARCHIVED, Set.of()
    );

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "traffic_source_id", nullable = false, updatable = false)
    private UUID trafficSourceId;

    @Column(name = "offer_id", nullable = false, updatable = false)
    private UUID offerId;

    @Column(name = "content_asset_id")
    private UUID contentAssetId;

    @Column(nullable = false, length = 160)
    private String name;

    @Column(nullable = false, length = 60)
    private String code;

    @Column(length = 2000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CampaignStatus status = CampaignStatus.DRAFT;

    @Column(nullable = false, length = 2)
    private String country;

    @Column(length = 10)
    private String language;

    @Column(name = "daily_budget")
    private BigDecimal dailyBudget;

    @Column(name = "budget_currency", length = 3)
    private String budgetCurrency;

    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", nullable = false, length = 20)
    private TargetType targetType = TargetType.NONE;

    @Column(name = "target_value")
    private BigDecimal targetValue;

    @Column(name = "start_date")
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "auto_tagging", nullable = false)
    private boolean autoTagging = true;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Campaign() {
    }

    public static Campaign create(
            UUID workspaceId,
            UUID trafficSourceId,
            UUID offerId,
            String name,
            String code,
            String description,
            String country,
            String language,
            BigDecimal dailyBudget,
            String budgetCurrency,
            TargetType targetType,
            BigDecimal targetValue,
            LocalDate startDate,
            LocalDate endDate,
            UUID contentAssetId,
            Boolean autoTagging,
            UUID createdBy
    ) {
        Campaign campaign = new Campaign();
        campaign.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        campaign.trafficSourceId = Objects.requireNonNull(trafficSourceId, "trafficSourceId cannot be null");
        campaign.offerId = Objects.requireNonNull(offerId, "offerId cannot be null");
        campaign.name = normalizeName(name);
        campaign.code = normalizeCode(code);
        campaign.description = normalizeDescription(description);
        campaign.country = normalizeCountry(country);
        campaign.language = normalizeLanguage(language);
        campaign.dailyBudget = normalizeAmount(dailyBudget, "dailyBudget");
        campaign.budgetCurrency = normalizeCurrency(budgetCurrency);
        campaign.targetType = targetType == null ? TargetType.NONE : targetType;
        campaign.targetValue = normalizeTarget(campaign.targetType, targetValue);
        campaign.startDate = startDate;
        campaign.endDate = endDate;
        validateDates(campaign.startDate, campaign.endDate);
        campaign.contentAssetId = contentAssetId;
        campaign.autoTagging = autoTagging == null || autoTagging;
        campaign.status = CampaignStatus.DRAFT;
        campaign.createdBy = createdBy;
        Instant now = Instant.now();
        campaign.createdAt = now;
        campaign.updatedAt = now;
        return campaign;
    }

    public void updateDetails(
            String newName,
            String newDescription,
            BigDecimal newDailyBudget,
            String newBudgetCurrency,
            TargetType newTargetType,
            BigDecimal newTargetValue,
            LocalDate newStartDate,
            LocalDate newEndDate
    ) {
        if (status == CampaignStatus.ARCHIVED || status == CampaignStatus.COMPLETED) {
            throw new IllegalStateException("Campaign cannot be edited in status " + status);
        }
        TargetType nextTargetType = newTargetType == null ? this.targetType : newTargetType;
        String nextName = newName == null ? this.name : normalizeName(newName);
        String nextDescription = newDescription == null ? this.description : normalizeDescription(newDescription);
        BigDecimal nextBudget = newDailyBudget == null ? this.dailyBudget : normalizeAmount(newDailyBudget, "dailyBudget");
        String nextCurrency = newBudgetCurrency == null ? this.budgetCurrency : normalizeCurrency(newBudgetCurrency);
        BigDecimal nextTarget = newTargetValue == null ? this.targetValue : normalizeTarget(nextTargetType, newTargetValue);
        if (newTargetType != null && newTargetType != this.targetType && newTargetValue == null) {
            nextTarget = normalizeTarget(nextTargetType, null);
        }
        LocalDate nextStart = newStartDate == null ? this.startDate : newStartDate;
        LocalDate nextEnd = newEndDate == null ? this.endDate : newEndDate;
        validateDates(nextStart, nextEnd);
        this.name = nextName;
        this.description = nextDescription;
        this.dailyBudget = nextBudget;
        this.budgetCurrency = nextCurrency;
        this.targetType = nextTargetType;
        this.targetValue = nextTarget;
        this.startDate = nextStart;
        this.endDate = nextEnd;
    }

    public void changeStatus(CampaignStatus next) {
        Objects.requireNonNull(next, "status cannot be null");
        if (next == status) {
            return;
        }
        if (!ALLOWED.get(status).contains(next)) {
            throw new IllegalStateException("Invalid campaign status transition");
        }
        this.status = next;
    }

    public void activateOnLaunchResult() {
        if (status == CampaignStatus.DRAFT) {
            this.status = CampaignStatus.ACTIVE;
            return;
        }
        if (status != CampaignStatus.ACTIVE) {
            throw new IllegalStateException("Campaign cannot be activated in status " + status);
        }
    }

    private static String normalizeName(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("name is required");
        }
        String trimmed = value.trim();
        if (trimmed.length() > 160) {
            throw new IllegalArgumentException("name exceeds 160 characters");
        }
        return trimmed;
    }

    private static String normalizeCode(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("code is required");
        }
        String trimmed = value.trim();
        if (trimmed.length() > 60 || !CODE.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("code must match ^[a-z0-9][a-z0-9_-]*$ and be at most 60 characters");
        }
        return trimmed;
    }

    private static String normalizeDescription(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > 2000) {
            throw new IllegalArgumentException("description exceeds 2000 characters");
        }
        return trimmed;
    }

    private static String normalizeCountry(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("country is required");
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (!COUNTRY.matcher(normalized).matches()) {
            throw new IllegalArgumentException("country must be an ISO 3166-1 alpha-2 code");
        }
        return normalized;
    }

    private static String normalizeLanguage(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() > 10 || !trimmed.matches("^[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8})*$")) {
            throw new IllegalArgumentException("language must be a BCP-47 code");
        }
        return trimmed;
    }

    private static BigDecimal normalizeAmount(BigDecimal value, String field) {
        if (value == null) {
            return null;
        }
        if (value.scale() > 6 || value.signum() < 0 || value.compareTo(MAX_AMOUNT) >= 0) {
            throw new IllegalArgumentException(field + " must be non-negative with at most 6 decimals");
        }
        return value;
    }

    private static String normalizeCurrency(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (!CURRENCY.matcher(normalized).matches()) {
            throw new IllegalArgumentException("budgetCurrency must be an ISO-4217 code");
        }
        return normalized;
    }

    private static BigDecimal normalizeTarget(TargetType targetType, BigDecimal targetValue) {
        if (targetType == TargetType.NONE) {
            if (targetValue != null) {
                throw new IllegalArgumentException("targetValue must be empty when targetType is NONE");
            }
            return null;
        }
        if (targetValue == null) {
            throw new IllegalArgumentException("targetValue is required when targetType is not NONE");
        }
        return normalizeAmount(targetValue, "targetValue");
    }

    private static void validateDates(LocalDate startDate, LocalDate endDate) {
        if (startDate != null && endDate != null && endDate.isBefore(startDate)) {
            throw new IllegalArgumentException("endDate must not be before startDate");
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

    public UUID getTrafficSourceId() {
        return trafficSourceId;
    }

    public UUID getOfferId() {
        return offerId;
    }

    public UUID getContentAssetId() {
        return contentAssetId;
    }

    public String getName() {
        return name;
    }

    public String getCode() {
        return code;
    }

    public String getDescription() {
        return description;
    }

    public CampaignStatus getStatus() {
        return status;
    }

    public String getCountry() {
        return country;
    }

    public String getLanguage() {
        return language;
    }

    public BigDecimal getDailyBudget() {
        return dailyBudget;
    }

    public String getBudgetCurrency() {
        return budgetCurrency;
    }

    public TargetType getTargetType() {
        return targetType;
    }

    public BigDecimal getTargetValue() {
        return targetValue;
    }

    public LocalDate getStartDate() {
        return startDate;
    }

    public LocalDate getEndDate() {
        return endDate;
    }

    public boolean isAutoTagging() {
        return autoTagging;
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
