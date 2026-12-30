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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "programs")
public class Program {

    private static final Map<ProgramStatus, Set<ProgramStatus>> ALLOWED_TRANSITIONS = Map.of(
            ProgramStatus.ACTIVE, Set.of(ProgramStatus.PAUSED, ProgramStatus.ENDED, ProgramStatus.ARCHIVED),
            ProgramStatus.PAUSED, Set.of(ProgramStatus.ACTIVE, ProgramStatus.ENDED, ProgramStatus.ARCHIVED),
            ProgramStatus.ENDED, Set.of(ProgramStatus.ARCHIVED),
            ProgramStatus.ARCHIVED, Set.of()
    );

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "network_account_id", nullable = false, updatable = false)
    private UUID networkAccountId;

    @Column(name = "external_program_id", length = 255)
    private String externalProgramId;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(name = "advertiser_name", length = 200)
    private String advertiserName;

    @Column(name = "program_url", length = 2048)
    private String programUrl;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ProgramStatus status = ProgramStatus.ACTIVE;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AffiliateSourceType source = AffiliateSourceType.MANUAL;

    @Column(name = "last_synced_at")
    private Instant lastSyncedAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "platform_payload", nullable = false)
    private Map<String, Object> platformPayload = new LinkedHashMap<>();

    @Column(name = "platform_schema_version", nullable = false, length = 20)
    private String platformSchemaVersion = "1";

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Program() {
    }

    public static Program create(
            UUID workspaceId,
            UUID networkAccountId,
            String externalProgramId,
            String name,
            String advertiserName,
            String programUrl,
            Map<String, Object> platformPayload,
            String platformSchemaVersion,
            UUID createdBy
    ) {
        Program program = new Program();
        program.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        program.networkAccountId = Objects.requireNonNull(networkAccountId, "networkAccountId cannot be null");
        program.externalProgramId = normalizeExternalId(externalProgramId);
        program.name = requireName(name);
        program.advertiserName = requireAdvertiserName(advertiserName);
        program.programUrl = normalizeOptionalUrl(programUrl, "Program URL");
        program.platformPayload = platformPayload == null ? new LinkedHashMap<>() : new LinkedHashMap<>(platformPayload);
        String schemaVersion = AffiliateNetwork.trimToNull(platformSchemaVersion);
        program.platformSchemaVersion = schemaVersion == null ? "1" : schemaVersion;
        program.createdBy = createdBy;
        program.status = ProgramStatus.ACTIVE;
        program.source = AffiliateSourceType.MANUAL;
        return program;
    }

    public void updateDetails(String newName, String newAdvertiserName, String newProgramUrl) {
        this.name = requireName(newName);
        this.advertiserName = requireAdvertiserName(newAdvertiserName);
        this.programUrl = normalizeOptionalUrl(newProgramUrl, "Program URL");
    }

    public void changeStatus(ProgramStatus nextStatus) {
        Objects.requireNonNull(nextStatus, "status cannot be null");
        if (nextStatus == this.status) {
            return;
        }
        if (!ALLOWED_TRANSITIONS.get(this.status).contains(nextStatus)) {
            throw new IllegalStateException("Invalid program status transition");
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
            status = ProgramStatus.ACTIVE;
        }
        if (source == null) {
            source = AffiliateSourceType.MANUAL;
        }
        if (platformPayload == null) {
            platformPayload = new LinkedHashMap<>();
        }
        if (platformSchemaVersion == null) {
            platformSchemaVersion = "1";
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

    public UUID getNetworkAccountId() {
        return networkAccountId;
    }

    public String getExternalProgramId() {
        return externalProgramId;
    }

    public String getName() {
        return name;
    }

    public String getAdvertiserName() {
        return advertiserName;
    }

    public String getProgramUrl() {
        return programUrl;
    }

    public ProgramStatus getStatus() {
        return status;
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

    private static String normalizeExternalId(String value) {
        String normalized = AffiliateNetwork.trimToNull(value);
        if (normalized != null && normalized.length() > 255) {
            throw new IllegalArgumentException("externalProgramId exceeds 255 characters");
        }
        return normalized;
    }

    private static String requireName(String value) {
        String normalized = AffiliateNetwork.requireText(value, "Program name").trim();
        if (normalized.length() > 200) {
            throw new IllegalArgumentException("Program name exceeds 200 characters");
        }
        return normalized;
    }

    private static String requireAdvertiserName(String value) {
        String normalized = AffiliateNetwork.trimToNull(value);
        if (normalized != null && normalized.length() > 200) {
            throw new IllegalArgumentException("advertiserName exceeds 200 characters");
        }
        return normalized;
    }

    private static String normalizeOptionalUrl(String value, String field) {
        String normalized = AffiliateNetwork.trimToNull(value);
        if (normalized != null) {
            if (!normalized.matches("(?i)^https?://.*") || normalized.length() > 2048) {
                throw new IllegalArgumentException(field + " must be http(s) and at most 2048 characters");
            }
        }
        return normalized;
    }
}
