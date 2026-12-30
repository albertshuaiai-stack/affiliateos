package com.affiliateos.backend.analytics.web;

import com.affiliateos.backend.analytics.application.RefreshRunView;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record RefreshRunResponse(
        UUID refreshRunId,
        UUID workspaceId,
        String triggerType,
        String sourceScope,
        LocalDate windowFrom,
        LocalDate windowTo,
        String status,
        String formulaVersion,
        int daysTotal,
        int daysSucceeded,
        int daysFailed,
        long rowsWritten,
        String errorSummary,
        Instant startedAt,
        Instant finishedAt,
        Instant createdAt
) {

    public static RefreshRunResponse from(RefreshRunView view) {
        return new RefreshRunResponse(
                view.id(), view.workspaceId(), view.triggerType(), view.sourceScope(),
                view.windowFrom(), view.windowTo(), view.status(), view.formulaVersion(),
                view.daysTotal(), view.daysSucceeded(), view.daysFailed(), view.rowsWritten(),
                view.errorSummary(), view.startedAt(), view.finishedAt(), view.createdAt());
    }
}
