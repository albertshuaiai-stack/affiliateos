package com.affiliateos.backend.notification.infrastructure;

import com.affiliateos.backend.notification.domain.NotificationCategory;
import com.affiliateos.backend.notification.domain.NotificationPreference;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface NotificationPreferenceRepository
        extends JpaRepository<NotificationPreference, UUID> {

    Optional<NotificationPreference> findByUserIdAndWorkspaceIdAndCategory(
            UUID userId,
            UUID workspaceId,
            NotificationCategory category
    );

    Optional<NotificationPreference> findByUserIdAndWorkspaceIdIsNullAndCategory(
            UUID userId,
            NotificationCategory category
    );

    List<NotificationPreference> findAllByUserIdAndWorkspaceIdIsNull(
            UUID userId
    );

    List<NotificationPreference> findAllByUserIdAndWorkspaceId(
            UUID userId,
            UUID workspaceId
    );
}
