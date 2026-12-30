package com.affiliateos.backend.notification.application;

import java.util.UUID;

/**
 * Result of {@link NotificationService#create}: {@code created == false}
 * means an existing notification with the same dedup key was returned.
 */
public record NotificationResult(
        UUID notificationId,
        boolean created
) {
}
