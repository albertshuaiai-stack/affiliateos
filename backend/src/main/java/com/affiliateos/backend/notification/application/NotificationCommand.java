package com.affiliateos.backend.notification.application;

import com.affiliateos.backend.notification.domain.NotificationCategory;
import com.affiliateos.backend.notification.domain.NotificationSeverity;

import java.util.Map;
import java.util.UUID;

/**
 * Internal command for creating a user notification (4.12 design §9.1).
 * Callers pass the recipient user id (never an email address), the template
 * code, whitelisted variables and an optional dedup key; title/body are
 * rendered server-side from the active template.
 */
public record NotificationCommand(
        UUID workspaceId,
        UUID recipientUserId,
        NotificationCategory category,
        String templateCode,
        String eventType,
        NotificationSeverity severity,
        Map<String, Object> variables,
        String dedupKey
) {
}
