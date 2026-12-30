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

import java.time.Instant;
import java.time.ZoneId;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

@Entity
@Table(name = "traffic_source_accounts")
public class TrafficSourceAccount {

    private static final Pattern CURRENCY = Pattern.compile("^[A-Z]{3}$");
    private static final Pattern GOOGLE_ACCOUNT = Pattern.compile("^[0-9]{4,33}$");
    private static final Pattern GENERIC_ACCOUNT = Pattern.compile("^[A-Za-z0-9_-]{4,64}$");

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "traffic_source", nullable = false, length = 40, updatable = false)
    private String trafficSource;

    @Column(name = "external_account_id", nullable = false, length = 64, updatable = false)
    private String externalAccountId;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(nullable = false, length = 64)
    private String timezone;

    @Column(name = "integration_connection_id")
    private UUID integrationConnectionId;

    @Column(name = "push_token_hash", length = 64)
    private String pushTokenHash;

    @Column(name = "token_version", nullable = false)
    private int tokenVersion = 1;

    @Column(name = "ads_push_enabled", nullable = false)
    private boolean adsPushEnabled = true;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TrafficSourceAccountStatus status = TrafficSourceAccountStatus.ACTIVE;

    @Column(name = "last_push_at")
    private Instant lastPushAt;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected TrafficSourceAccount() {
    }

    public static TrafficSourceAccount create(
            UUID workspaceId,
            String trafficSource,
            String externalAccountId,
            String name,
            String currency,
            String timezone,
            String pushTokenHash,
            UUID createdBy
    ) {
        TrafficSourceAccount account = new TrafficSourceAccount();
        account.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        account.trafficSource = requireNonBlank(trafficSource, "trafficSource");
        account.externalAccountId = normalizeExternalAccountId(account.trafficSource, externalAccountId);
        String normalizedName = requireNonBlank(name, "name");
        if (normalizedName.length() > 120) {
            throw new IllegalArgumentException("name exceeds 120 characters");
        }
        account.name = normalizedName;
        String normalizedCurrency = requireNonBlank(currency, "currency").toUpperCase(java.util.Locale.ROOT);
        if (!CURRENCY.matcher(normalizedCurrency).matches()) {
            throw new IllegalArgumentException("currency must be an ISO-4217 code");
        }
        account.currency = normalizedCurrency;
        String normalizedTimezone = requireNonBlank(timezone, "timezone");
        try {
            ZoneId.of(normalizedTimezone);
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("timezone must be a valid IANA zone");
        }
        account.timezone = normalizedTimezone;
        account.pushTokenHash = normalizeTokenHash(pushTokenHash, true);
        account.tokenVersion = 1;
        account.adsPushEnabled = true;
        account.status = TrafficSourceAccountStatus.ACTIVE;
        account.createdBy = createdBy;
        Instant now = Instant.now();
        account.createdAt = now;
        account.updatedAt = now;
        return account;
    }

    public void rotateToken(String newTokenHash) {
        if (status != TrafficSourceAccountStatus.ACTIVE) {
            throw new IllegalStateException("Only an ACTIVE traffic source account can rotate its token");
        }
        this.pushTokenHash = normalizeTokenHash(newTokenHash, false);
        this.tokenVersion = tokenVersion + 1;
    }

    public void revoke() {
        if (status == TrafficSourceAccountStatus.REVOKED) {
            return;
        }
        this.status = TrafficSourceAccountStatus.REVOKED;
        this.pushTokenHash = null;
    }

    public void rename(String newName) {
        String normalized = requireNonBlank(newName, "name");
        if (normalized.length() > 120) {
            throw new IllegalArgumentException("name exceeds 120 characters");
        }
        this.name = normalized;
    }

    static String normalizeExternalAccountId(String trafficSource, String externalAccountId) {
        String raw = requireNonBlank(externalAccountId, "externalAccountId");
        if ("GOOGLE_ADS".equals(trafficSource)) {
            String normalized = raw.replace("-", "").trim();
            if (!GOOGLE_ACCOUNT.matcher(normalized).matches()) {
                throw new IllegalArgumentException("Google Ads customer id must be 4-33 digits (dashes are stripped)");
            }
            return normalized;
        }
        if (!GENERIC_ACCOUNT.matcher(raw).matches()) {
            throw new IllegalArgumentException("externalAccountId is invalid");
        }
        return raw;
    }

    private static String normalizeTokenHash(String hash, boolean allowNull) {
        if (hash == null || hash.isBlank()) {
            if (allowNull) {
                return null;
            }
            throw new IllegalArgumentException("pushTokenHash is required");
        }
        String normalized = hash.trim().toLowerCase(java.util.Locale.ROOT);
        if (!normalized.matches("^[0-9a-f]{64}$")) {
            throw new IllegalArgumentException("pushTokenHash must be a SHA-256 hex digest");
        }
        return normalized;
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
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

    public String getTrafficSource() {
        return trafficSource;
    }

    public String getExternalAccountId() {
        return externalAccountId;
    }

    public String getName() {
        return name;
    }

    public String getCurrency() {
        return currency;
    }

    public String getTimezone() {
        return timezone;
    }

    public UUID getIntegrationConnectionId() {
        return integrationConnectionId;
    }

    public String getPushTokenHash() {
        return pushTokenHash;
    }

    public int getTokenVersion() {
        return tokenVersion;
    }

    public boolean isAdsPushEnabled() {
        return adsPushEnabled;
    }

    public TrafficSourceAccountStatus getStatus() {
        return status;
    }

    public Instant getLastPushAt() {
        return lastPushAt;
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
