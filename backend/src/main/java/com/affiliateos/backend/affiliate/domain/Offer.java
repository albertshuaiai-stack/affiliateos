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

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

@Entity
@Table(name = "offers")
public class Offer {

    private static final Pattern CURRENCY_PATTERN = Pattern.compile("^[A-Z]{3}$");
    private static final Pattern COUNTRY_PATTERN = Pattern.compile("^[A-Z]{2}$");

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "program_id", nullable = false, updatable = false)
    private UUID programId;

    @Column(name = "external_offer_id", length = 255)
    private String externalOfferId;

    @Column(nullable = false, length = 200)
    private String name;

    @Column
    private String description;

    @Column(name = "landing_url", nullable = false, length = 2048)
    private String landingUrl;

    @Column(name = "tracking_url", nullable = false, length = 2048)
    private String trackingUrl;

    @Column(name = "terms_url", length = 2048)
    private String termsUrl;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OfferStatus status = OfferStatus.ACTIVE;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private List<String> countries = new ArrayList<>();

    @Column(length = 80)
    private String category;

    @Column(length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AffiliateSourceType source = AffiliateSourceType.MANUAL;

    @Column(name = "last_synced_at")
    private Instant lastSyncedAt;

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

    protected Offer() {
    }

    public static Offer create(
            UUID workspaceId,
            UUID programId,
            String externalOfferId,
            String name,
            String description,
            String landingUrl,
            String trackingUrl,
            String termsUrl,
            List<String> countries,
            String category,
            String currency,
            Map<String, Object> platformPayload,
            String platformSchemaVersion,
            UUID createdBy
    ) {
        Offer offer = new Offer();
        offer.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        offer.programId = Objects.requireNonNull(programId, "programId cannot be null");
        offer.externalOfferId = AffiliateNetwork.trimToNull(externalOfferId);
        offer.name = AffiliateNetwork.requireMaxLength(
                AffiliateNetwork.requireText(name, "Offer name").trim(), 200, "Offer name");
        offer.description = AffiliateNetwork.trimToNull(description);
        if (offer.description != null && offer.description.length() > 4000) {
            throw new IllegalArgumentException("Offer description exceeds 4000 characters");
        }
        offer.landingUrl = requireHttpUrl(landingUrl, "Landing URL");
        offer.trackingUrl = requireHttpUrl(trackingUrl, "Tracking URL");
        offer.termsUrl = trimToNullUrl(termsUrl, "Terms URL");

        java.util.LinkedHashSet<String> uniqueCountries = new java.util.LinkedHashSet<>();
        if (countries != null) {
            for (String country : countries) {
                String normalized = AffiliateNetwork.requireText(country, "Country").trim().toUpperCase(Locale.ROOT);
                if (!COUNTRY_PATTERN.matcher(normalized).matches()) {
                    throw new IllegalArgumentException("Country must be ISO 3166-1 alpha-2");
                }
                uniqueCountries.add(normalized);
            }
        }
        if (uniqueCountries.size() > 50) {
            throw new IllegalArgumentException("At most 50 countries are allowed");
        }
        offer.countries = new ArrayList<>(uniqueCountries);

        offer.category = AffiliateNetwork.trimToNull(category);
        String normalizedCurrency = AffiliateNetwork.trimToNull(currency);
        if (normalizedCurrency != null) {
            normalizedCurrency = normalizedCurrency.toUpperCase(Locale.ROOT);
            if (!CURRENCY_PATTERN.matcher(normalizedCurrency).matches()) {
                throw new IllegalArgumentException("Offer currency must be an ISO-4217 code");
            }
        }
        offer.currency = normalizedCurrency;
        offer.platformPayload = platformPayload == null ? new LinkedHashMap<>() : new LinkedHashMap<>(platformPayload);
        offer.platformSchemaVersion = AffiliateNetwork.trimToNull(platformSchemaVersion);
        offer.createdBy = createdBy;
        offer.status = OfferStatus.ACTIVE;
        offer.source = AffiliateSourceType.MANUAL;
        return offer;
    }

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
        if (status == null) {
            status = OfferStatus.ACTIVE;
        }
        if (source == null) {
            source = AffiliateSourceType.MANUAL;
        }
        if (countries == null) {
            countries = new ArrayList<>();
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

    public UUID getProgramId() {
        return programId;
    }

    public String getExternalOfferId() {
        return externalOfferId;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public String getLandingUrl() {
        return landingUrl;
    }

    public String getTrackingUrl() {
        return trackingUrl;
    }

    public String getTermsUrl() {
        return termsUrl;
    }

    public OfferStatus getStatus() {
        return status;
    }

    public List<String> getCountries() {
        return countries == null ? null : List.copyOf(countries);
    }

    public String getCategory() {
        return category;
    }

    public String getCurrency() {
        return currency;
    }

    public AffiliateSourceType getSource() {
        return source;
    }

    public Instant getLastSyncedAt() {
        return lastSyncedAt;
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

    private static String requireHttpUrl(String value, String field) {
        String normalized = AffiliateNetwork.trimToNull(value);
        if (normalized == null || !normalized.matches("(?i)^https?://.*") || normalized.length() > 2048) {
            throw new IllegalArgumentException(field + " must be http(s) and at most 2048 characters");
        }
        return normalized;
    }

    private static String trimToNullUrl(String value, String field) {
        String normalized = AffiliateNetwork.trimToNull(value);
        if (normalized != null && (!normalized.matches("(?i)^https?://.*") || normalized.length() > 2048)) {
            throw new IllegalArgumentException(field + " must be http(s) and at most 2048 characters");
        }
        return normalized;
    }
}
