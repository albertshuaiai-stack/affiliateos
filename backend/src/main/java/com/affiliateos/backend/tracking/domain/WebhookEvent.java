package com.affiliateos.backend.tracking.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.ColumnTransformer;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Inbound webhook envelope (auth result + dedupe fingerprint + processing state).
 * Raw payload is only stored for authenticated events; auth failures keep metadata only.
 */
@Entity
@Table(name = "webhook_events")
public class WebhookEvent {

    private static final Pattern FINGERPRINT = Pattern.compile("^[0-9a-f]{64}$");

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", nullable = false, updatable = false)
    private UUID workspaceId;

    @Column(name = "network_account_id", nullable = false, updatable = false)
    private UUID networkAccountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false, length = 30)
    private WebhookSourceType sourceType = WebhookSourceType.AFFILIATE_POSTBACK;

    @Column(name = "event_fingerprint", nullable = false, updatable = false, length = 64)
    private String eventFingerprint;

    @Enumerated(EnumType.STRING)
    @Column(name = "auth_result", nullable = false, length = 20)
    private WebhookAuthResult authResult = WebhookAuthResult.OK;

    @Enumerated(EnumType.STRING)
    @Column(name = "processing_status", nullable = false, length = 20)
    private WebhookProcessingStatus processingStatus = WebhookProcessingStatus.RECEIVED;

    @Column(name = "content_type", length = 100)
    private String contentType;

    @ColumnTransformer(read = "remote_ip::text", write = "?::inet")
    @Column(name = "remote_ip")
    private String remoteIp;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "raw_payload", columnDefinition = "jsonb")
    private Map<String, Object> rawPayload;

    @Column(name = "received_at", nullable = false, updatable = false)
    private Instant receivedAt;

    @Column(name = "processed_at")
    private Instant processedAt;

    @Column(name = "error_code", length = 60)
    private String errorCode;

    protected WebhookEvent() {
    }

    public static WebhookEvent create(
            UUID workspaceId,
            UUID networkAccountId,
            WebhookSourceType sourceType,
            String eventFingerprint,
            WebhookAuthResult authResult,
            WebhookProcessingStatus processingStatus,
            String contentType,
            String remoteIp,
            Map<String, Object> rawPayload,
            Instant receivedAt
    ) {
        WebhookEvent event = new WebhookEvent();
        event.workspaceId = Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        event.networkAccountId = Objects.requireNonNull(networkAccountId, "networkAccountId cannot be null");
        event.sourceType = sourceType == null ? WebhookSourceType.AFFILIATE_POSTBACK : sourceType;
        if (eventFingerprint == null || !FINGERPRINT.matcher(eventFingerprint).matches()) {
            throw new IllegalArgumentException("eventFingerprint must be a SHA-256 hex digest");
        }
        event.eventFingerprint = eventFingerprint;
        event.authResult = authResult == null ? WebhookAuthResult.OK : authResult;
        event.processingStatus = processingStatus == null ? WebhookProcessingStatus.RECEIVED : processingStatus;
        event.contentType = contentType == null || contentType.isBlank() ? null : contentType.trim();
        event.remoteIp = remoteIp == null || remoteIp.isBlank() ? null : remoteIp.trim();
        event.rawPayload = rawPayload == null ? null : new LinkedHashMap<>(rawPayload);
        event.receivedAt = receivedAt == null ? Instant.now() : receivedAt;
        if (event.authResult != WebhookAuthResult.OK) {
            // auth failures never store the body
            event.rawPayload = null;
            event.errorCode = event.authResult.name();
        }
        return event;
    }

    public void markProcessed(WebhookProcessingStatus status, String errorCode, Instant now) {
        Objects.requireNonNull(status, "status cannot be null");
        if (status == WebhookProcessingStatus.RECEIVED) {
            throw new IllegalArgumentException("terminal status required");
        }
        if (processingStatus != WebhookProcessingStatus.RECEIVED) {
            throw new IllegalStateException("Webhook event is already processed");
        }
        this.processingStatus = status;
        this.errorCode = errorCode == null || errorCode.isBlank() ? null : errorCode.trim();
        this.processedAt = now == null ? Instant.now() : now;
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

    public WebhookSourceType getSourceType() {
        return sourceType;
    }

    public String getEventFingerprint() {
        return eventFingerprint;
    }

    public WebhookAuthResult getAuthResult() {
        return authResult;
    }

    public WebhookProcessingStatus getProcessingStatus() {
        return processingStatus;
    }

    public String getContentType() {
        return contentType;
    }

    public String getRemoteIp() {
        return remoteIp;
    }

    public Map<String, Object> getRawPayload() {
        return rawPayload == null ? null : new LinkedHashMap<>(rawPayload);
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }

    public String getErrorCode() {
        return errorCode;
    }
}
