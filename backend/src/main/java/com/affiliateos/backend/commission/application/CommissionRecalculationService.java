package com.affiliateos.backend.commission.application;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * 4.7 recalculation endpoint (commission:manage). Phase A: the conversion sweep / rule-based
 * estimate engine is not implemented yet; the endpoint validates the request and returns zero
 * counters (the ledger stays observation-driven via 4.6 events). Recorded as a known gap for 4.7 follow-up.
 */
@Service
public class CommissionRecalculationService {

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;

    public CommissionRecalculationService(WorkspaceLookup workspaceLookup, WorkspaceAuthorizationService authorizationService) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
    }

    @Transactional(readOnly = true)
    public CommissionViews.RecalculationResult recalc(UUID workspaceId, UUID actorUserId, UUID offerId,
                                                      LocalDate dateFrom, LocalDate dateTo) {
        if (dateFrom == null || dateTo == null || dateFrom.isAfter(dateTo)) {
            throw new CommissionValidationException("dateFrom and dateTo are required in order.");
        }
        if (ChronoUnit.DAYS.between(dateFrom, dateTo) > 366) {
            throw new CommissionValidationException("window must be at most 366 days.");
        }
        authorizationService.requirePermission(actorUserId, workspaceId, CommissionAdjustmentService.PERM_MANAGE);
        return new CommissionViews.RecalculationResult(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
    }
}
