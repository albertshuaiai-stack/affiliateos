package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.domain.MetricRefreshRun;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record RefreshRunView(
        UUID id,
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

    public static RefreshRunView from(MetricRefreshRun run) {
        return new RefreshRunView(
                run.getId(),
                run.getWorkspaceId(),
                run.getTriggerType() == null ? null : run.getTriggerType().name(),
                run.getSourceScope() == null ? null : run.getSourceScope().name(),
                run.getWindowFrom(),
                run.getWindowTo(),
                run.getStatus() == null ? null : run.getStatus().name(),
                run.getFormulaVersion(),
                run.getDaysTotal(),
                run.getDaysSucceeded(),
                run.getDaysFailed(),
                run.getRowsWritten(),
                run.getErrorSummary(),
                run.getStartedAt(),
                run.getFinishedAt(),
                run.getCreatedAt()
        );
    }
}
