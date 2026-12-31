package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.domain.AnalyticsFormulaVersion;
import com.affiliateos.backend.analytics.domain.MetricRefreshRun;
import com.affiliateos.backend.analytics.domain.RefreshRunStatus;
import com.affiliateos.backend.analytics.domain.RefreshSourceScope;
import com.affiliateos.backend.analytics.domain.RefreshTriggerType;
import com.affiliateos.backend.analytics.infrastructure.MetricRefreshRunRepository;
import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Refresh request entry (4.10 §5.1 POST /analytics/refresh, §7): lock
 * Workspace -> requirePermissionForUpdate(analytics:manage) -> validate ->
 * single active run (partial unique; 409 ANALYTICS_REFRESH_IN_PROGRESS) ->
 * audit ANALYTICS_REFRESH_REQUESTED in the same transaction. Execution is
 * done by {@link MetricRefreshExecutor}. A repeated Idempotency-Key returns
 * the existing run and does not create a new one.
 */
@Service
public class MetricRefreshService {

    public static final int MAX_WINDOW_DAYS = 366;
    public static final int DEFAULT_WINDOW_DAYS = 7;

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final MetricRefreshRunRepository runRepository;
    private final AuditLogService auditLogService;

    public MetricRefreshService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            MetricRefreshRunRepository runRepository,
            AuditLogService auditLogService
    ) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.runRepository = runRepository;
        this.auditLogService = auditLogService;
    }

    @Transactional
    public RefreshRunView requestRefresh(
            UUID actorUserId,
            UUID workspaceId,
            LocalDate windowFrom,
            LocalDate windowTo,
            String rawSourceScope,
            String idempotencyKey
    ) {
        workspaceLookup.lockForUpdate(workspaceId)
                .orElseThrow(WorkspaceAccessDeniedException::new);
        authorizationService.requirePermissionForUpdate(
                actorUserId, workspaceId, AnalyticsPermissions.MANAGE);

        RefreshSourceScope scope = parseScope(rawSourceScope);
        if (!scope.supportedInPhaseA()) {
            throw new InvalidAnalyticsRequestException(
                    "sourceScope is not supported in Phase A (only ALL).");
        }
        if ((windowFrom == null) != (windowTo == null)) {
            throw new InvalidAnalyticsRequestException(
                    "windowFrom and windowTo must be provided together.");
        }
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate to = windowTo == null ? today : windowTo;
        LocalDate from = windowFrom == null ? to.minusDays(DEFAULT_WINDOW_DAYS - 1L) : windowFrom;
        if (from.isAfter(to)) {
            throw new InvalidAnalyticsRequestException("windowFrom must not be after windowTo.");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_WINDOW_DAYS) {
            throw new InvalidAnalyticsRequestException("Refresh window must not exceed 366 days.");
        }
        if (idempotencyKey != null
                && (idempotencyKey.isBlank() || idempotencyKey.length() > 128)) {
            throw new InvalidAnalyticsRequestException("Idempotency-Key is invalid.");
        }
        if (idempotencyKey != null) {
            Optional<MetricRefreshRun> existing =
                    runRepository.findFirstByWorkspaceIdAndIdempotencyKey(workspaceId, idempotencyKey);
            if (existing.isPresent()) {
                return RefreshRunView.from(existing.get());
            }
        }
        if (runRepository.existsByWorkspaceIdAndStatusIn(
                workspaceId, List.of(RefreshRunStatus.QUEUED, RefreshRunStatus.RUNNING))) {
            throw new AnalyticsRefreshInProgressException();
        }

        Instant now = Instant.now();
        MetricRefreshRun run = MetricRefreshRun.queued(
                workspaceId, RefreshTriggerType.MANUAL, scope, from, to,
                AnalyticsFormulaVersion.CURRENT, actorUserId, idempotencyKey, now);
        try {
            run = runRepository.saveAndFlush(run);
        } catch (DataIntegrityViolationException exception) {
            throw new AnalyticsRefreshInProgressException();
        }

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("windowFrom", from.toString());
        metadata.put("windowTo", to.toString());
        metadata.put("sourceScope", scope.name());
        metadata.put("triggerType", RefreshTriggerType.MANUAL.name());
        auditLogService.recordSuccess(
                actorUserId, workspaceId, "ANALYTICS_REFRESH_REQUESTED",
                "ANALYTICS_REFRESH_RUN", run.getId().toString(), metadata);

        return RefreshRunView.from(run);
    }

    private static RefreshSourceScope parseScope(String raw) {
        if (raw == null || raw.isBlank()) {
            return RefreshSourceScope.ALL;
        }
        try {
            return RefreshSourceScope.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new InvalidAnalyticsRequestException("sourceScope is invalid.");
        }
    }
}
