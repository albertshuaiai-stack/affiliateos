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

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

@Entity
@Table(name = "affiliate_networks")
public class AffiliateNetwork {

    private static final Pattern CODE_PATTERN =
            Pattern.compile("^[a-z0-9][a-z0-9_-]*$");
    private static final Pattern CURRENCY_PATTERN =
            Pattern.compile("^[A-Z]{3}$");

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 60)
    private String code;

    @Column(nullable = false, length = 160)
    private String name;

    @Column(name = "website_url", length = 2048)
    private String websiteUrl;

    @Column(name = "default_currency", length = 3)
    private String defaultCurrency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AffiliateNetworkStatus status = AffiliateNetworkStatus.ACTIVE;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AffiliateNetwork() {
    }

    public static AffiliateNetwork create(
            String code,
            String name,
            String websiteUrl,
            String defaultCurrency
    ) {
        AffiliateNetwork network = new AffiliateNetwork();

        String normalizedCode = requireText(code, "Affiliate network code")
                .trim()
                .toLowerCase(Locale.ROOT);
        if (!CODE_PATTERN.matcher(normalizedCode).matches()) {
            throw new IllegalArgumentException("Affiliate network code is invalid");
        }
        network.code = normalizedCode;
        network.name = requireMaxLength(
                requireText(name, "Affiliate network name").trim(),
                160,
                "Affiliate network name"
        );

        String normalizedUrl = trimToNull(websiteUrl);
        if (normalizedUrl != null) {
            if (!normalizedUrl.matches("(?i)^https?://.*") || normalizedUrl.length() > 2048) {
                throw new IllegalArgumentException("Website URL must be http(s) and at most 2048 characters");
            }
        }
        network.websiteUrl = normalizedUrl;

        String normalizedCurrency = trimToNull(defaultCurrency);
        if (normalizedCurrency != null) {
            normalizedCurrency = normalizedCurrency.toUpperCase(Locale.ROOT);
            if (!CURRENCY_PATTERN.matcher(normalizedCurrency).matches()) {
                throw new IllegalArgumentException("Default currency must be an ISO-4217 code");
            }
        }
        network.defaultCurrency = normalizedCurrency;
        network.status = AffiliateNetworkStatus.ACTIVE;
        return network;
    }

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
        if (status == null) {
            status = AffiliateNetworkStatus.ACTIVE;
        }
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public String getWebsiteUrl() {
        return websiteUrl;
    }

    public String getDefaultCurrency() {
        return defaultCurrency;
    }

    public AffiliateNetworkStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    static String requireText(String value, String field) {
        Objects.requireNonNull(value, field + " cannot be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " cannot be blank");
        }
        return value;
    }

    static String requireMaxLength(String value, int max, String field) {
        if (value.length() > max) {
            throw new IllegalArgumentException(field + " exceeds " + max + " characters");
        }
        return value;
    }

    static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
