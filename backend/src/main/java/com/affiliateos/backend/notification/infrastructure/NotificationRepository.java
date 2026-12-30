package com.affiliateos.backend.notification.infrastructure;

import com.affiliateos.backend.notification.domain.Notification;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.UUID;

public interface NotificationRepository
        extends JpaRepository<Notification, UUID>,
        JpaSpecificationExecutor<Notification> {

    Optional<Notification> findByIdAndRecipientUserIdAndInAppVisibleTrue(
            UUID notificationId,
            UUID recipientUserId
    );

    Optional<Notification> findFirstByRecipientUserIdAndWorkspaceIdAndDedupKey(
            UUID recipientUserId,
            UUID workspaceId,
            String dedupKey
    );

    Optional<Notification> findFirstByRecipientUserIdAndWorkspaceIdIsNullAndDedupKey(
            UUID recipientUserId,
            String dedupKey
    );

    Optional<Notification> findFirstByRecipientUserIdIsNullAndDedupKey(
            String dedupKey
    );
}
