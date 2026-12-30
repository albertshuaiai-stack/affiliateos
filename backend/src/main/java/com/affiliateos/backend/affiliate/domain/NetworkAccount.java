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
import java.util.UUID;

@Entity
@Table(name = "network_accounts")
public class NetworkAccount {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "network_id", nullable = false, updatable = false)
    private UUID networkId;

    @Column(nullable = false, length = 120)
    private String label;

    @Column(name = "external_account_id", length = 255)
    private String externalAccountId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private NetworkAccountStatus status = NetworkAccountStatus.ACTIVE;

    @Enumerated(EnumType.STRING)
    @Column(name = "sync_status", nullable = false, length = 20)
    private NetworkAccountSyncStatus syncStatus = NetworkAccountSyncStatus.NEVER_SYNCED;

    @Column(name = "mapping_version", length = 50)
    private String mappingVersion;

    @Column(name = "last_cursor")
    private String lastCursor;

    @Column(name = "last_sync_at")
    private Instant lastSyncAt;

    @Column(name = "last_success_at")
    private Instant lastSuccessAt;

    @Column(name = "last_error", length = 500)
    private String lastError;

    @Column(name = "adapter_code", length = 60)
    private String adapterCode;

    @Column(name = "adapter_version", length = 20)
    private String adapterVersion;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected NetworkAccount() {
    }

    public static NetworkAccount create(
            UUID workspaceId,
            UUID networkId,
            String label,
            String externalAccountId,
            String adapterCode,
            String adapterVersion,
            UUID createdBy
    ) {
        NetworkAccount account = new NetworkAccount();
        account.workspaceId = java.util.Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        account.networkId = java.util.Objects.requireNonNull(networkId, "networkId cannot be null");
        account.label = AffiliateNetwork.requireMaxLength(
                AffiliateNetwork.requireText(label, "Account label").trim(), 120, "Account label");
        account.externalAccountId = AffiliateNetwork.trimToNull(externalAccountId);
        if (account.externalAccountId != null && account.externalAccountId.length() > 255) {
            throw new IllegalArgumentException("externalAccountId exceeds 255 characters");
        }
        String normalizedAdapterCode = AffiliateNetwork.trimToNull(adapterCode);
        if (normalizedAdapterCode != null && normalizedAdapterCode.length() > 60) {
            throw new IllegalArgumentException("adapterCode exceeds 60 characters");
        }
        account.adapterCode = normalizedAdapterCode;
        String normalizedAdapterVersion = AffiliateNetwork.trimToNull(adapterVersion);
        if (normalizedAdapterVersion != null && normalizedAdapterVersion.length() > 20) {
            throw new IllegalArgumentException("adapterVersion exceeds 20 characters");
        }
        account.adapterVersion = normalizedAdapterVersion;
        account.createdBy = createdBy;
        account.status = NetworkAccountStatus.ACTIVE;
        account.syncStatus = NetworkAccountSyncStatus.NEVER_SYNCED;
        return account;
    }

    public void changeLabel(String label) {
        this.label = AffiliateNetwork.requireMaxLength(
                AffiliateNetwork.requireText(label, "Account label").trim(),
                120,
                "Account label"
        );
    }

    public void changeExternalAccountId(String externalAccountId) {
        String normalized = AffiliateNetwork.trimToNull(externalAccountId);
        if (normalized != null && normalized.length() > 255) {
            throw new IllegalArgumentException("externalAccountId exceeds 255 characters");
        }
        this.externalAccountId = normalized;
    }

    public void changeStatus(NetworkAccountStatus status) {
        this.status = java.util.Objects.requireNonNull(status, "status cannot be null");
    }

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
        if (status == null) {
            status = NetworkAccountStatus.ACTIVE;
        }
        if (syncStatus == null) {
            syncStatus = NetworkAccountSyncStatus.NEVER_SYNCED;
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

    public UUID getNetworkId() {
        return networkId;
    }

    public String getLabel() {
        return label;
    }

    public String getExternalAccountId() {
        return externalAccountId;
    }

    public NetworkAccountStatus getStatus() {
        return status;
    }

    public NetworkAccountSyncStatus getSyncStatus() {
        return syncStatus;
    }

    public String getMappingVersion() {
        return mappingVersion;
    }

    public String getLastCursor() {
        return lastCursor;
    }

    public Instant getLastSyncAt() {
        return lastSyncAt;
    }

    public Instant getLastSuccessAt() {
        return lastSuccessAt;
    }

    public String getLastError() {
        return lastError;
    }

    public String getAdapterCode() {
        return adapterCode;
    }

    public String getAdapterVersion() {
        return adapterVersion;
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
