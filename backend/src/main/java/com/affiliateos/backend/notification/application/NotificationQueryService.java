package com.affiliateos.backend.notification.application;

import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.notification.domain.Notification;
import com.affiliateos.backend.notification.domain.NotificationCategory;
import com.affiliateos.backend.notification.domain.NotificationStatus;
import com.affiliateos.backend.notification.infrastructure.NotificationRepository;

import jakarta.persistence.criteria.Predicate;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * In-app notification queries and state changes of the recipient's own
 * notifications only (4.12.2, design §2.2/§4.1). A notification that belongs
 * to another user or is not in-app visible is reported as 404. When a
 * notification is workspace-scoped the caller must still be an ACTIVE member
 * holding the required permission in that workspace.
 */
@Service
public class NotificationQueryService {

    private static final int MAX_PAGE_SIZE = 100;

    private final NotificationRepository notificationRepository;
    private final WorkspaceAuthorizationService authorizationService;
    private final Clock clock;

    public NotificationQueryService(
            NotificationRepository notificationRepository,
            WorkspaceAuthorizationService authorizationService,
            Clock clock
    ) {
        this.notificationRepository = notificationRepository;
        this.authorizationService = authorizationService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Page<Notification> listMine(
            UUID userId,
            UUID workspaceId,
            NotificationStatus status,
            NotificationCategory category,
            int page,
            int size
    ) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new NotificationValidationException(
                    "Page must be non-negative and size must be between 1 and 100."
            );
        }
        if (workspaceId != null) {
            authorizationService.requirePermission(
                    userId,
                    workspaceId,
                    NotificationPermissions.NOTIFICATIONS_READ
            );
        }
        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(
                        Sort.Order.desc("createdAt"),
                        Sort.Order.asc("id")
                )
        );
        return notificationRepository.findAll(
                mineSpecification(userId, workspaceId, status, category, true),
                pageable
        );
    }

    @Transactional(readOnly = true)
    public Notification getMine(UUID userId, UUID notificationId) {
        return requireMine(
                userId,
                notificationId,
                NotificationPermissions.NOTIFICATIONS_READ
        );
    }

    @Transactional
    public Notification markRead(UUID userId, UUID notificationId) {
        Notification notification = requireMine(
                userId,
                notificationId,
                NotificationPermissions.NOTIFICATIONS_MANAGE
        );
        if (notification.getStatus() == NotificationStatus.ARCHIVED) {
            throw new InvalidNotificationStateException();
        }
        notification.markRead(clock.instant());
        return notificationRepository.saveAndFlush(notification);
    }

    @Transactional
    public Notification archive(UUID userId, UUID notificationId) {
        Notification notification = requireMine(
                userId,
                notificationId,
                NotificationPermissions.NOTIFICATIONS_MANAGE
        );
        notification.archive(clock.instant());
        return notificationRepository.saveAndFlush(notification);
    }

    @Transactional
    public int markAllRead(UUID userId, UUID workspaceId) {
        if (workspaceId != null) {
            authorizationService.requirePermission(
                    userId,
                    workspaceId,
                    NotificationPermissions.NOTIFICATIONS_MANAGE
            );
        }
        List<Notification> unread = notificationRepository.findAll(
                mineSpecification(
                        userId,
                        workspaceId,
                        NotificationStatus.UNREAD,
                        null,
                        true
                )
        );
        Instant now = clock.instant();
        for (Notification notification : unread) {
            notification.markRead(now);
        }
        if (!unread.isEmpty()) {
            notificationRepository.saveAllAndFlush(unread);
        }
        return unread.size();
    }

    private Notification requireMine(
            UUID userId,
            UUID notificationId,
            String permission
    ) {
        Notification notification = notificationRepository
                .findByIdAndRecipientUserIdAndInAppVisibleTrue(
                        notificationId,
                        userId
                )
                .orElseThrow(NotificationNotFoundException::new);
        if (notification.getWorkspaceId() != null) {
            authorizationService.requirePermission(
                    userId,
                    notification.getWorkspaceId(),
                    permission
            );
        }
        return notification;
    }

    private static Specification<Notification> mineSpecification(
            UUID userId,
            UUID workspaceId,
            NotificationStatus status,
            NotificationCategory category,
            boolean inAppVisibleOnly
    ) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("recipientUserId"), userId));
            if (inAppVisibleOnly) {
                predicates.add(cb.isTrue(root.get("inAppVisible")));
            }
            if (workspaceId != null) {
                predicates.add(cb.equal(root.get("workspaceId"), workspaceId));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (category != null) {
                predicates.add(cb.equal(root.get("category"), category));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }
}
