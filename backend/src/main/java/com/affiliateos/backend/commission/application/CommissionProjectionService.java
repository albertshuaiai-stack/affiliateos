package com.affiliateos.backend.commission.application;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.UUID;

/** 4.7 projection rebuild trigger (commission:manage; replays observations/ledger; no ledger writes). */
@Service
public class CommissionProjectionService {

    private final CommissionLedgerService ledgerService;
    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;

    public CommissionProjectionService(CommissionLedgerService ledgerService, WorkspaceLookup workspaceLookup,
                                       WorkspaceAuthorizationService authorizationService) {
        this.ledgerService = ledgerService;
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
    }

    @Transactional
    public CommissionViews.RebuildResult rebuild(UUID workspaceId, UUID actorUserId, UUID conversionId,
                                                 LocalDate dateFrom, LocalDate dateTo) {
        workspaceLookup.lockForUpdate(workspaceId).orElseThrow(WorkspaceAccessDeniedException::new);
        authorizationService.requirePermissionForUpdate(actorUserId, workspaceId, CommissionAdjustmentService.PERM_MANAGE);
        if (dateFrom != null && dateTo != null && dateFrom.isAfter(dateTo)) {
            throw new CommissionValidationException("dateFrom must not be after dateTo.");
        }
        CommissionLedgerService.RebuildResult result = ledgerService.rebuildProjection(workspaceId, conversionId, dateFrom, dateTo);
        return new CommissionViews.RebuildResult(result.rebuilt(), result.mismatches());
    }
}
