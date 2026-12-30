package com.affiliateos.backend.notification.domain;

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
import java.util.UUID;

/**
 * In-app notification (4.12 design §3.3.2). State machine: UNREAD -&gt; READ |
 * ARCHIVED, READ -&gt; ARCHIVED; ARCHIVED is final. Re-reading a READ notification
 * and re-archiving an ARCHIVED one are idempotent; reading an ARCHIVED
 * notification is an invalid state transition.
 */
@Entity
@Table(name = "notifications")
public class Notification {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "workspace_id", updatable = false)
    private UUID workspaceId;

    @Column(name = "recipient_user_id", updatable = false)
    private UUID recipientUserId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private NotificationCategory category;

    @Column(name = "event_type", nullable = false, length = 80)
    private String eventType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private NotificationSeverity severity = NotificationSeverity.INFO;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(nullable = false, columnDefinition = "text")
    private String body;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, Object> data = new LinkedHashMap<>();

    @Column(name = "in_app_visible", nullable = false)
    private boolean inAppVisible = true;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private NotificationStatus status = NotificationStatus.UNREAD;

    @Column(name = "read_at")
    private Instant readAt;

    @Column(name = "archived_at")
    private Instant archivedAt;

    @Column(name = "dedup_key", length = 200)
    private String dedupKey;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Notification() {
    }

    public Notification(
            UUID workspaceId,
            UUID recipientUserId,
            NotificationCategory category,
            String eventType,
            NotificationSeverity severity,
            String title,
            String body,
            Map<String, Object> data,
            boolean inAppVisible,
            String dedupKey,
            Instant expiresAt
    ) {
        this.workspaceId = workspaceId;
        this.recipientUserId = recipientUserId;
        this.category = Objects.requireNonNull(category, "category");
        this.eventType = Objects.requireNonNull(eventType, "eventType");
        this.severity = severity == null ? NotificationSeverity.INFO : severity;
        this.title = Objects.requireNonNull(title, "title");
        this.body = Objects.requireNonNull(body, "body");
        this.data = data == null ? new LinkedHashMap<>() : new LinkedHashMap<>(data);
        this.inAppVisible = inAppVisible;
        this.status = NotificationStatus.UNREAD;
        this.dedupKey = dedupKey;
        this.expiresAt = expiresAt;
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

    public void markRead(Instant now) {
        Objects.requireNonNull(now, "now");
        if (status == NotificationStatus.ARCHIVED) {
            throw new IllegalStateException(
                    "An archived notification cannot be marked as read."
            );
        }
        if (status == NotificationStatus.READ) {
            return;
        }
        this.status = NotificationStatus.READ;
        this.readAt = now;
        this.updatedAt = now;
    }

    public void archive(Instant now) {
        Objects.requireNonNull(now, "now");
        if (status == NotificationStatus.ARCHIVED) {
            return;
        }
        this.status = NotificationStatus.ARCHIVED;
        this.archivedAt = now;
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public UUID getWorkspaceId() {
        return workspaceId;
    }

    public UUID getRecipientUserId() {
        return recipientUserId;
    }

    public NotificationCategory getCategory() {
        return category;
    }

    public String getEventType() {
        return eventType;
    }

    public NotificationSeverity getSeverity() {
        return severity;
    }

    public String getTitle() {
        return title;
    }

    public String getBody() {
        return body;
    }

    public Map<String, Object> getData() {
        return data == null ? Map.of() : Map.copyOf(data);
    }

    public boolean isInAppVisible() {
        return inAppVisible;
    }

    public NotificationStatus getStatus() {
        return status;
    }

    public Instant getReadAt() {
        return readAt;
    }

    public Instant getArchivedAt() {
        return archivedAt;
    }

    public String getDedupKey() {
        return dedupKey;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
