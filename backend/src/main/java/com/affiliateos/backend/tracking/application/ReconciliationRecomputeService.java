package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.tracking.application.TrackingViews.ReconciliationRunView;
import com.affiliateos.backend.tracking.domain.ReconciliationTrigger;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * D2 (Phase A acceptance chain): minimal manual recompute entry for 4.6.4
 * reconciliation, on top of the existing {@link ReconciliationService}
 * (trigger = MANUAL) and the existing reconciliation_runs /
 * reconciliation_records tables. No new migration: the
 * ck_reconciliation_runs_trigger CHECK (V19) already allows MANUAL.
 *
 * <p>Semantics (same as the 4.9 scheduled task handler
 * tracking.reconciliation.recompute): every trigger creates a new run and a
 * new immutable snapshot set as of now; the read API keeps returning the
 * latest as_of per cell, so a repeated trigger on the same window yields the
 * same cell/flagged counts and the same visible records. Manual triggers of
 * the same workspace are serialised by the Workspace row lock (lock order
 * Workspace -> Actor Membership -> target rows), so concurrent requests run
 * one after another and never duplicate a run's records.</p>
 */
@Service
public class ReconciliationRecomputeService {

    public static final int MAX_WINDOW_DAYS = 366;

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final ReconciliationService reconciliationService;
    private final AuditLogService auditLogService;

    public ReconciliationRecomputeService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            ReconciliationService reconciliationService,
            AuditLogService auditLogService
    ) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.reconciliationService = reconciliationService;
        this.auditLogService = auditLogService;
    }

    @Transactional
    public ReconciliationRunView recompute(
            UUID actorUserId,
            UUID workspaceId,
            LocalDate dateFrom,
            LocalDate dateTo
    ) {
        workspaceLookup.lockForUpdate(workspaceId)
                .orElseThrow(WorkspaceAccessDeniedException::new);
        authorizationService.requirePermissionForUpdate(
                actorUserId, workspaceId, TrackingPermissions.MANAGE);
        if (dateFrom == null || dateTo == null) {
            throw new TrackingValidationException("dateFrom and dateTo are required.");
        }
        if (dateFrom.isAfter(dateTo)) {
            throw new TrackingValidationException("dateFrom must not be after dateTo.");
        }
        if (ChronoUnit.DAYS.between(dateFrom, dateTo) + 1 > MAX_WINDOW_DAYS) {
            throw new TrackingValidationException("Reconciliation window must not exceed 366 days.");
        }

        ReconciliationRunView run = reconciliationService.recompute(
                workspaceId, dateFrom, dateTo, ReconciliationTrigger.MANUAL, null);

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("windowFrom", dateFrom.toString());
        metadata.put("windowTo", dateTo.toString());
        metadata.put("cellCount", run.cellCount());
        metadata.put("flaggedCount", run.flaggedCount());
        metadata.put("trigger", "MANUAL");
        auditLogService.recordSuccess(
                actorUserId, workspaceId, "RECONCILIATION_RECOMPUTED",
                "RECONCILIATION_RUN", run.runId().toString(), metadata);

        return run;
    }
}
