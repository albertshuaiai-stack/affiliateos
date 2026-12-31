package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.domain.MetricRefreshRun;
import com.affiliateos.backend.analytics.domain.RefreshRunStatus;
import com.affiliateos.backend.analytics.infrastructure.MetricRefreshRunRepository;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.UUID;

/**
 * Read side of refresh runs (4.10 §5.1 GET /refresh-runs, /refresh-runs/{id}).
 * analytics:read only (OWNER/ADMIN); workspace-scoped (cross-workspace id ->
 * 404 ANALYTICS_REFRESH_NOT_FOUND); page 0+, size 1..100; newest first.
 */
@Service
public class MetricRefreshRunQueryService {

    public static final int MAX_PAGE_SIZE = 100;

    private final WorkspaceAuthorizationService authorizationService;
    private final MetricRefreshRunRepository runRepository;

    public MetricRefreshRunQueryService(
            WorkspaceAuthorizationService authorizationService,
            MetricRefreshRunRepository runRepository
    ) {
        this.authorizationService = authorizationService;
        this.runRepository = runRepository;
    }

    @Transactional(readOnly = true)
    public Page<RefreshRunView> listRuns(
            UUID actorUserId,
            UUID workspaceId,
            String rawStatus,
            int page,
            int size
    ) {
        authorizationService.requirePermission(actorUserId, workspaceId, AnalyticsPermissions.READ);
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidAnalyticsRequestException("page/size are out of range.");
        }
        Pageable pageable = PageRequest.of(page, size,
                Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")));
        Page<MetricRefreshRun> runs;
        if (rawStatus == null || rawStatus.isBlank()) {
            runs = runRepository.findAllByWorkspaceId(workspaceId, pageable);
        } else {
            RefreshRunStatus status;
            try {
                status = RefreshRunStatus.valueOf(rawStatus.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException exception) {
                throw new InvalidAnalyticsRequestException("status is invalid.");
            }
            runs = runRepository.findAllByWorkspaceIdAndStatus(workspaceId, status, pageable);
        }
        return runs.map(RefreshRunView::from);
    }

    @Transactional(readOnly = true)
    public RefreshRunView getRun(UUID actorUserId, UUID workspaceId, UUID runId) {
        authorizationService.requirePermission(actorUserId, workspaceId, AnalyticsPermissions.READ);
        MetricRefreshRun run = runRepository.findByIdAndWorkspaceId(runId, workspaceId)
                .orElseThrow(AnalyticsRefreshRunNotFoundException::new);
        return RefreshRunView.from(run);
    }
}
