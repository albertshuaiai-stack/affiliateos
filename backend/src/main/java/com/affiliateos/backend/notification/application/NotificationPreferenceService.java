package com.affiliateos.backend.notification.application;

import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.notification.domain.NotificationCategory;
import com.affiliateos.backend.notification.domain.NotificationPreference;
import com.affiliateos.backend.notification.infrastructure.NotificationPreferenceRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Self-service notification preferences (4.12.2): a user may only change their
 * own preferences. Resolution order: workspace override -&gt; global default
 * -&gt; category default. Critical categories (SECURITY) cannot be disabled;
 * the server forces them on and returns the effective value.
 */
@Service
public class NotificationPreferenceService {

    private final NotificationPreferenceRepository preferenceRepository;
    private final WorkspaceAuthorizationService authorizationService;

    public NotificationPreferenceService(
            NotificationPreferenceRepository preferenceRepository,
            WorkspaceAuthorizationService authorizationService
    ) {
        this.preferenceRepository = preferenceRepository;
        this.authorizationService = authorizationService;
    }

    @Transactional(readOnly = true)
    public List<PreferenceView> listMine(UUID userId, UUID workspaceId) {
        if (workspaceId != null) {
            authorizationService.requirePermission(
                    userId,
                    workspaceId,
                    NotificationPermissions.NOTIFICATIONS_READ
            );
        }
        Map<NotificationCategory, NotificationPreference> global =
                new EnumMap<>(NotificationCategory.class);
        for (NotificationPreference preference
                : preferenceRepository.findAllByUserIdAndWorkspaceIdIsNull(userId)) {
            global.put(preference.getCategory(), preference);
        }
        Map<NotificationCategory, NotificationPreference> workspace =
                new EnumMap<>(NotificationCategory.class);
        if (workspaceId != null) {
            for (NotificationPreference preference
                    : preferenceRepository.findAllByUserIdAndWorkspaceId(
                    userId,
                    workspaceId
            )) {
                workspace.put(preference.getCategory(), preference);
            }
        }

        List<PreferenceView> views = new ArrayList<>();
        for (NotificationCategory category : NotificationCategory.values()) {
            NotificationPreference workspacePreference = workspace.get(category);
            NotificationPreference globalPreference = global.get(category);
            boolean emailEnabled;
            boolean inAppEnabled;
            String source;
            if (workspacePreference != null) {
                emailEnabled = workspacePreference.isEmailEnabled();
                inAppEnabled = workspacePreference.isInAppEnabled();
                source = "WORKSPACE";
            } else if (globalPreference != null) {
                emailEnabled = globalPreference.isEmailEnabled();
                inAppEnabled = globalPreference.isInAppEnabled();
                source = "GLOBAL";
            } else {
                emailEnabled = category.defaultEmailEnabled();
                inAppEnabled = category.defaultInAppEnabled();
                source = "DEFAULT";
            }
            if (category.critical()) {
                emailEnabled = true;
                inAppEnabled = true;
            }
            views.add(new PreferenceView(
                    category.name(),
                    emailEnabled,
                    inAppEnabled,
                    source,
                    category.critical()
            ));
        }
        return views;
    }

    @Transactional
    public PreferenceView updateMine(
            UUID userId,
            UUID workspaceId,
            NotificationCategory category,
            boolean emailEnabled,
            boolean inAppEnabled
    ) {
        if (category == null) {
            throw new NotificationValidationException("category is required.");
        }
        if (workspaceId != null) {
            authorizationService.requirePermission(
                    userId,
                    workspaceId,
                    NotificationPermissions.NOTIFICATIONS_READ
            );
        }
        boolean forced = category.critical();
        boolean effectiveEmail = forced || emailEnabled;
        boolean effectiveInApp = forced || inAppEnabled;

        NotificationPreference preference = workspaceId != null
                ? preferenceRepository
                .findByUserIdAndWorkspaceIdAndCategory(
                        userId,
                        workspaceId,
                        category
                )
                .orElse(null)
                : preferenceRepository
                .findByUserIdAndWorkspaceIdIsNullAndCategory(userId, category)
                .orElse(null);
        if (preference == null) {
            preference = new NotificationPreference(
                    userId,
                    workspaceId,
                    category,
                    effectiveEmail,
                    effectiveInApp
            );
        } else {
            preference.update(effectiveEmail, effectiveInApp);
        }
        preference = preferenceRepository.saveAndFlush(preference);
        return new PreferenceView(
                category.name(),
                preference.isEmailEnabled(),
                preference.isInAppEnabled(),
                workspaceId != null ? "WORKSPACE" : "GLOBAL",
                forced
        );
    }
}
