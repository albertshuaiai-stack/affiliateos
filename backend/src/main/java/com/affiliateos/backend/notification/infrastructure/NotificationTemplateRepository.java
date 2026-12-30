package com.affiliateos.backend.notification.infrastructure;

import com.affiliateos.backend.notification.domain.NotificationTemplate;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface NotificationTemplateRepository
        extends JpaRepository<NotificationTemplate, UUID> {

    Optional<NotificationTemplate>
    findFirstByCodeAndChannelAndLocaleAndStatus(
            String code,
            String channel,
            String locale,
            String status
    );
}
