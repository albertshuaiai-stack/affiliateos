package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.domain.ReportingSettings;
import com.affiliateos.backend.analytics.infrastructure.ReportingSettingsRepository;
import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Workspace reporting settings (4.10 §5.1 GET/PUT /settings, §6.2 audit).
 * Read requires analytics:read; write locks the workspace, requires
 * analytics:manage, validates the IANA time zone / week start (1..7) and
 * records ANALYTICS_SETTINGS_UPDATED in the same transaction. No row =
 * defaults (UTC, Monday); the row is created lazily on the first update.
 */
@Service
public class ReportingSettingsService {

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final ReportingSettingsRepository settingsRepository;
    private final AuditLogService auditLogService;

    public ReportingSettingsService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            ReportingSettingsRepository settingsRepository,
            AuditLogService auditLogService
    ) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.settingsRepository = settingsRepository;
        this.auditLogService = auditLogService;
    }

    @Transactional(readOnly = true)
    public ReportingSettingsView getSettings(UUID actorUserId, UUID workspaceId) {
        authorizationService.requirePermission(actorUserId, workspaceId, AnalyticsPermissions.READ);
        return ReportingSettingsView.from(workspaceId, settingsRepository.findById(workspaceId).orElse(null));
    }

    @Transactional
    public ReportingSettingsView updateSettings(
            UUID actorUserId,
            UUID workspaceId,
            String displayTimezone,
            Integer weekStart
    ) {
        workspaceLookup.lockForUpdate(workspaceId)
                .orElseThrow(WorkspaceAccessDeniedException::new);
        authorizationService.requirePermissionForUpdate(
                actorUserId, workspaceId, AnalyticsPermissions.MANAGE);
        if (displayTimezone == null && weekStart == null) {
            throw new InvalidAnalyticsRequestException("At least one setting must be provided.");
        }
        if (displayTimezone != null) {
            try {
                ReportingSettings.validateTimezone(displayTimezone);
            } catch (IllegalArgumentException exception) {
                throw new InvalidAnalyticsRequestException("displayTimezone is invalid.");
            }
        }
        if (weekStart != null) {
            try {
                ReportingSettings.validateWeekStart(weekStart);
            } catch (IllegalArgumentException exception) {
                throw new InvalidAnalyticsRequestException("weekStart must be between 1 and 7.");
            }
        }

        Instant now = Instant.now();
        ReportingSettings settings = settingsRepository.findById(workspaceId)
                .orElseGet(() -> ReportingSettings.defaults(workspaceId, actorUserId, now));
        settings.update(displayTimezone, weekStart, actorUserId, now);
        ReportingSettings saved = settingsRepository.saveAndFlush(settings);

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("displayTimezone", saved.getDisplayTimezone());
        metadata.put("weekStart", saved.getWeekStart());
        auditLogService.recordSuccess(
                actorUserId, workspaceId, "ANALYTICS_SETTINGS_UPDATED",
                "ANALYTICS_SETTINGS", workspaceId.toString(), metadata);

        return ReportingSettingsView.from(workspaceId, saved);
    }
}
