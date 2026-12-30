package com.affiliateos.backend.notification.web;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.notification.application.NotificationPreferenceService;
import com.affiliateos.backend.notification.application.NotificationQueryService;
import com.affiliateos.backend.notification.application.NotificationValidationException;
import com.affiliateos.backend.notification.domain.Notification;
import com.affiliateos.backend.notification.domain.NotificationCategory;
import com.affiliateos.backend.notification.domain.NotificationStatus;

import jakarta.validation.Valid;

import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * In-app notification API (4.12.2): the person is always the JWT subject;
 * users only ever see/modify their own notifications and preferences. Every
 * response is no-store.
 */
@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {

    private final NotificationQueryService queryService;
    private final NotificationPreferenceService preferenceService;

    public NotificationController(
            NotificationQueryService queryService,
            NotificationPreferenceService preferenceService
    ) {
        this.queryService = queryService;
        this.preferenceService = preferenceService;
    }

    @GetMapping
    public ResponseEntity<NotificationPageResponse> listMine(
            @RequestParam(required = false) String workspaceId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String category,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = resolveUserId(jwt);
        Page<Notification> notifications = queryService.listMine(
                userId,
                parseUuid(workspaceId, "workspaceId"),
                parseStatus(status),
                parseCategory(category),
                page,
                size
        );
        return noStore(ResponseEntity.ok(), NotificationPageResponse.from(notifications));
    }

    @GetMapping("/{notificationId}")
    public ResponseEntity<NotificationResponse> getMine(
            @PathVariable UUID notificationId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = resolveUserId(jwt);
        return noStore(
                ResponseEntity.ok(),
                NotificationResponse.from(
                        queryService.getMine(userId, notificationId)
                )
        );
    }

    @PostMapping("/{notificationId}/read")
    public ResponseEntity<NotificationResponse> markRead(
            @PathVariable UUID notificationId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = resolveUserId(jwt);
        return noStore(
                ResponseEntity.ok(),
                NotificationResponse.from(
                        queryService.markRead(userId, notificationId)
                )
        );
    }

    @PostMapping("/read-all")
    public ResponseEntity<MarkAllReadResponse> markAllRead(
            @RequestBody(required = false) MarkAllReadRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = resolveUserId(jwt);
        int updated = queryService.markAllRead(
                userId,
                request == null ? null : request.workspaceId()
        );
        return noStore(
                ResponseEntity.ok(),
                new MarkAllReadResponse(updated)
        );
    }

    @PostMapping("/{notificationId}/archive")
    public ResponseEntity<NotificationResponse> archive(
            @PathVariable UUID notificationId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = resolveUserId(jwt);
        return noStore(
                ResponseEntity.ok(),
                NotificationResponse.from(
                        queryService.archive(userId, notificationId)
                )
        );
    }

    @GetMapping("/preferences")
    public ResponseEntity<List<PreferenceResponse>> listPreferences(
            @RequestParam(required = false) String workspaceId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = resolveUserId(jwt);
        List<PreferenceResponse> preferences = preferenceService
                .listMine(userId, parseUuid(workspaceId, "workspaceId"))
                .stream()
                .map(PreferenceResponse::from)
                .toList();
        return noStore(ResponseEntity.ok(), preferences);
    }

    @PutMapping("/preferences")
    public ResponseEntity<PreferenceResponse> updatePreference(
            @Valid @RequestBody UpdateNotificationPreferenceRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID userId = resolveUserId(jwt);
        return noStore(
                ResponseEntity.ok(),
                PreferenceResponse.from(
                        preferenceService.updateMine(
                                userId,
                                request.workspaceId(),
                                parseCategory(request.category()),
                                request.emailEnabled(),
                                request.inAppEnabled()
                        )
                )
        );
    }

    private static UUID parseUuid(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException exception) {
            throw new NotificationValidationException(
                    field + " must be a valid UUID."
            );
        }
    }

    private static NotificationStatus parseStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return NotificationStatus.valueOf(raw.trim());
        } catch (IllegalArgumentException exception) {
            throw new NotificationValidationException(
                    "status must be one of UNREAD, READ, ARCHIVED."
            );
        }
    }

    private static NotificationCategory parseCategory(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return NotificationCategory.valueOf(raw.trim());
        } catch (IllegalArgumentException exception) {
            throw new NotificationValidationException(
                    "category is not a valid notification category."
            );
        }
    }

    private static UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }

    private static <T> ResponseEntity<T> noStore(
            ResponseEntity.BodyBuilder builder,
            T body
    ) {
        return builder
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(body);
    }
}
