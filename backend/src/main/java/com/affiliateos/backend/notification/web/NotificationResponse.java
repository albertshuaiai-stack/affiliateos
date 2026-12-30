package com.affiliateos.backend.notification.web;

import com.affiliateos.backend.notification.domain.Notification;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record NotificationResponse(
        UUID id,
        UUID workspaceId,
        String category,
        String eventType,
        String severity,
        String title,
        String body,
        Map<String, Object> data,
        boolean inAppVisible,
        String status,
        Instant readAt,
        Instant archivedAt,
        Instant createdAt
) {

    public static NotificationResponse from(Notification notification) {
        return new NotificationResponse(
                notification.getId(),
                notification.getWorkspaceId(),
                notification.getCategory().name(),
                notification.getEventType(),
                notification.getSeverity().name(),
                notification.getTitle(),
                notification.getBody(),
                notification.getData(),
                notification.isInAppVisible(),
                notification.getStatus().name(),
                notification.getReadAt(),
                notification.getArchivedAt(),
                notification.getCreatedAt()
        );
    }
}
