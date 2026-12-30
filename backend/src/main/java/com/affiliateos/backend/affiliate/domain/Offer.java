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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Entity
@Table(name = "offers")
public class Offer {

    private static final Pattern CURRENCY_PATTERN = Pattern.compile("^[A-Z]{3}$");
    private static final Pattern COUNTRY_PATTERN = Pattern.compile("^[A-Z]{2}$");
    private static final Pattern SUBID_PARAM_PATTERN =
            Pattern.compile("(?i)([?&](subid|sub2id)=|\\{(subid|sub2id)\\})");

    private static final Map<OfferStatus, Set<OfferStatus>> ALLOWED_TRANSITIONS = Map.of(
            OfferStatus.ACTIVE, Set.of(OfferStatus.PAUSED, OfferStatus.EXPIRED, OfferStatus.ARCHIVED),
            OfferStatus.PAUSED, Set.of(OfferStatus.ACTIVE, OfferStatus.EXPIRED, OfferStatus.ARCHIVED),
            OfferStatus.EXPIRED, Set.of(OfferStatus.ARCHIVED),
            OfferStatus.ARCHIVED, Set.of()
    );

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
        offer.externalOfferId = normalizeExternalOfferId(externalOfferId);
        offer.name = requireOfferName(name);
        offer.description = requireDescription(description);
        offer.landingUrl = requireLandingUrl(landingUrl);
        offer.trackingUrl = requireTrackingUrl(trackingUrl);
        offer.termsUrl = normalizeTermsUrl(termsUrl);
        offer.countries = normalizeCountries(countries);
        offer.category = requireCategory(category);
        offer.currency = normalizeCurrency(currency);
        offer.platformPayload = platformPayload == null ? new LinkedHashMap<>() : new LinkedHashMap<>(platformPayload);
        offer.platformSchemaVersion = AffiliateNetwork.trimToNull(platformSchemaVersion);
        offer.createdBy = createdBy;
        offer.status = OfferStatus.ACTIVE;
        offer.source = AffiliateSourceType.MANUAL;
        return offer;
    }

    public void changeExternalOfferId(String newExternalOfferId) {
        this.externalOfferId = normalizeExternalOfferId(newExternalOfferId);
    }

    public void changeName(String newName) {
        this.name = requireOfferName(newName);
    }

    public void changeDescription(String newDescription) {
        this.description = requireDescription(newDescription);
    }

    public void changeLandingUrl(String newLandingUrl) {
        this.landingUrl = requireLandingUrl(newLandingUrl);
    }

    public void changeTrackingUrl(String newTrackingUrl) {
        this.trackingUrl = requireTrackingUrl(newTrackingUrl);
    }

    public void changeTermsUrl(String newTermsUrl) {
        this.termsUrl = normalizeTermsUrl(newTermsUrl);
    }

    public void changeCountries(List<String> newCountries) {
        this.countries = normalizeCountries(newCountries);
    }

    public void changeCategory(String newCategory) {
        this.category = requireCategory(newCategory);
    }

    public void changeCurrency(String newCurrency) {
        this.currency = normalizeCurrency(newCurrency);
    }

    public void changeStatus(OfferStatus nextStatus) {
        Objects.requireNonNull(nextStatus, "status cannot be null");
        if (nextStatus == this.status) {
            return;
        }
        if (!ALLOWED_TRANSITIONS.get(this.status).contains(nextStatus)) {
            throw new IllegalStateException("Invalid offer status transition");
        }
        this.status = nextStatus;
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

    private static String normalizeExternalOfferId(String value) {
        String normalized = AffiliateNetwork.trimToNull(value);
        if (normalized != null && normalized.length() > 255) {
            throw new IllegalArgumentException("externalOfferId exceeds 255 characters");
        }
        return normalized;
    }

    private static String requireOfferName(String value) {
        String normalized = AffiliateNetwork.requireText(value, "Offer name").trim();
        if (normalized.length() > 200) {
            throw new IllegalArgumentException("Offer name exceeds 200 characters");
        }
        return normalized;
    }

    private static String requireDescription(String value) {
        String normalized = AffiliateNetwork.trimToNull(value);
        if (normalized != null && normalized.length() > 4000) {
            throw new IllegalArgumentException("Offer description exceeds 4000 characters");
        }
        return normalized;
    }

    private static String requireLandingUrl(String value) {
        String normalized = requireHttpUrl(value, "Landing URL");
        rejectClickIdentifiers(normalized, "Landing URL");
        return normalized;
    }

    private static String requireTrackingUrl(String value) {
        String normalized = requireHttpUrl(value, "Tracking URL");
        rejectClickIdentifiers(normalized, "Tracking URL");
        if (SUBID_PARAM_PATTERN.matcher(normalized).find()) {
            throw new IllegalArgumentException("Tracking URL must not contain subid or sub2id parameters");
        }
        return normalized;
    }

    private static void rejectClickIdentifiers(String url, String field) {
        String lower = url.toLowerCase(Locale.ROOT);
        if (lower.contains("gclid") || lower.contains("clickid")) {
            throw new IllegalArgumentException(field + " must not contain fixed click identifiers");
        }
    }

    private static String normalizeTermsUrl(String value) {
        String normalized = AffiliateNetwork.trimToNull(value);
        if (normalized != null && (!normalized.matches("(?i)^https?://.*") || normalized.length() > 2048)) {
            throw new IllegalArgumentException("Terms URL must be http(s) and at most 2048 characters");
        }
        return normalized;
    }

    private static String requireHttpUrl(String value, String field) {
        String normalized = AffiliateNetwork.trimToNull(value);
        if (normalized == null || !normalized.matches("(?i)^https?://.*") || normalized.length() > 2048) {
            throw new IllegalArgumentException(field + " must be http(s) and at most 2048 characters");
        }
        return normalized;
    }

    private static List<String> normalizeCountries(List<String> countries) {
        LinkedHashSet<String> uniqueCountries = new LinkedHashSet<>();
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
        return new ArrayList<>(uniqueCountries);
    }

    private static String requireCategory(String value) {
        String normalized = AffiliateNetwork.trimToNull(value);
        if (normalized != null && normalized.length() > 80) {
            throw new IllegalArgumentException("Offer category exceeds 80 characters");
        }
        return normalized;
    }

    private static String normalizeCurrency(String value) {
        String normalized = AffiliateNetwork.trimToNull(value);
        if (normalized != null) {
            normalized = normalized.toUpperCase(Locale.ROOT);
            if (!CURRENCY_PATTERN.matcher(normalized).matches()) {
                throw new IllegalArgumentException("Offer currency must be an ISO-4217 code");
            }
        }
        return normalized;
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
}
