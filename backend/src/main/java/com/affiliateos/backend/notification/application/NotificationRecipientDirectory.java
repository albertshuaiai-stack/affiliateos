package com.affiliateos.backend.notification.application;

import com.affiliateos.backend.identity.domain.UserAccount;
import com.affiliateos.backend.identity.infrastructure.UserAccountRepository;

import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Resolves whether a notification recipient is an ACTIVE user (4.12 design
 * §6.1: 收件人必须 ACTIVE 用户). Single narrow dependency on the identity
 * module (allowlisted in the ArchUnit baseline).
 */
@Component
public class NotificationRecipientDirectory {

    private final UserAccountRepository userAccountRepository;

    public NotificationRecipientDirectory(UserAccountRepository userAccountRepository) {
        this.userAccountRepository = userAccountRepository;
    }

    public boolean isActiveUser(UUID userId) {
        if (userId == null) {
            return false;
        }
        return userAccountRepository.findById(userId)
                .map(UserAccount::isActive)
                .orElse(false);
    }
}
