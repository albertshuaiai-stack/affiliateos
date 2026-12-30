package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.application.AnalyticsExportViews.Download;
import com.affiliateos.backend.analytics.application.AnalyticsExportViews.Job;
import com.affiliateos.backend.analytics.application.AnalyticsExportViews.Queued;
import com.affiliateos.backend.analytics.domain.ExportJob;
import com.affiliateos.backend.analytics.domain.ExportJobStatus;
import com.affiliateos.backend.analytics.domain.ExportReportType;
import com.affiliateos.backend.analytics.infrastructure.ExportJobRepository;
import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 4.10.6 export API service (design §5.1 / §7 / R3-05 方案 A):
 * <ul>
 *   <li>POST /exports: lock Workspace -> requirePermissionForUpdate(analytics:export)
 *       -> reportType whitelist (Phase A: OVERVIEW_TREND, CAMPAIGN_PERFORMANCE) ->
 *       params whitelist (dateFrom + dateTo, <= 366 days, optional currency) ->
 *       Idempotency-Key returns the existing job -> per-workspace daily quota
 *       (default 20 new jobs per UTC day) and concurrent RUNNING limit (2) ->
 *       429 ANALYTICS_EXPORT_QUOTA_EXCEEDED -> create QUEUED job -> audit
 *       ANALYTICS_EXPORT_REQUESTED (metadata reportType/dateFrom/dateTo/
 *       filtersDigest, no raw filter values). Returns 202 {exportId, status}.</li>
 *   <li>GET /exports, GET /exports/{id}: analytics:export, newest first,
 *       page 0+/size 1..100, cross-workspace -> 404 ANALYTICS_EXPORT_NOT_FOUND;
 *       file_store/file_ref are never returned.</li>
 *   <li>GET /exports/{id}/download: analytics:export; QUEUED/RUNNING -> 409
 *       ANALYTICS_EXPORT_NOT_READY; FAILED -> 409 ANALYTICS_EXPORT_FAILED;
 *       expired (EXPIRED, or SUCCEEDED past expires_at -> lazily marked
 *       EXPIRED) -> 409 ANALYTICS_EXPORT_EXPIRED; increments downloaded_count
 *       and audits ANALYTICS_EXPORT_DOWNLOADED in the same transaction.</li>
 * </ul>
 */
@Service
public class AnalyticsExportService {

    public static final int MAX_PAGE_SIZE = 100;
    private static final Set<String> PARAM_KEYS = Set.of("dateFrom", "dateTo", "currency");

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final ExportJobRepository jobRepository;
    private final AuditLogService auditLogService;
    private final AnalyticsExportProperties properties;
    private final LocalExportFileStore fileStore;
    private final AnalyticsExportJobStateService stateService;

    public AnalyticsExportService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            ExportJobRepository jobRepository,
            AuditLogService auditLogService,
            AnalyticsExportProperties properties,
            LocalExportFileStore fileStore,
            AnalyticsExportJobStateService stateService
    ) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.jobRepository = jobRepository;
        this.auditLogService = auditLogService;
        this.properties = properties;
        this.fileStore = fileStore;
        this.stateService = stateService;
    }

    @Transactional
    public Queued requestExport(
            UUID actorUserId,
            UUID workspaceId,
            String rawReportType,
            Map<String, Object> rawParams,
            String idempotencyKey
    ) {
        workspaceLookup.lockForUpdate(workspaceId)
                .orElseThrow(WorkspaceAccessDeniedException::new);
        authorizationService.requirePermissionForUpdate(
                actorUserId, workspaceId, AnalyticsPermissions.EXPORT);

        ExportReportType reportType = parseReportType(rawReportType);
        if (!reportType.supportedInPhaseA()) {
            throw new InvalidAnalyticsRequestException(
                    "reportType is not supported in Phase A (OVERVIEW_TREND, CAMPAIGN_PERFORMANCE).");
        }
        Map<String, Object> params = validateParams(rawParams);
        if (idempotencyKey != null
                && (idempotencyKey.isBlank() || idempotencyKey.length() > 128)) {
            throw new InvalidAnalyticsRequestException("Idempotency-Key is invalid.");
        }
        if (idempotencyKey != null) {
            ExportJob existing = jobRepository
                    .findFirstByWorkspaceIdAndIdempotencyKey(workspaceId, idempotencyKey).orElse(null);
            if (existing != null) {
                return new Queued(existing.getId(), existing.getStatus().name());
            }
        }

        Instant now = Instant.now();
        Instant dayStart = LocalDate.now(ZoneOffset.UTC).atStartOfDay(ZoneOffset.UTC).toInstant();
        if (jobRepository.countByWorkspaceIdAndCreatedAtGreaterThanEqual(workspaceId, dayStart)
                >= properties.getDailyQuota()) {
            throw new AnalyticsExportQuotaExceededException();
        }
        if (jobRepository.countByWorkspaceIdAndStatus(workspaceId, ExportJobStatus.RUNNING)
                >= properties.getMaxConcurrentPerWorkspace()) {
            throw new AnalyticsExportQuotaExceededException();
        }

        ExportJob job = ExportJob.queued(
                workspaceId, actorUserId, reportType, params, idempotencyKey, now);
        try {
            job = jobRepository.saveAndFlush(job);
        } catch (DataIntegrityViolationException exception) {
            throw new AnalyticsExportQuotaExceededException();
        }

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("reportType", reportType.name());
        metadata.put("dateFrom", params.get("dateFrom"));
        metadata.put("dateTo", params.get("dateTo"));
        metadata.put("filtersDigest", digest(reportType, params));
        auditLogService.recordSuccess(
                actorUserId, workspaceId, "ANALYTICS_EXPORT_REQUESTED",
                "ANALYTICS_EXPORT", job.getId().toString(), metadata);

        return new Queued(job.getId(), job.getStatus().name());
    }

    @Transactional(readOnly = true)
    public Page<Job> listExports(
            UUID actorUserId,
            UUID workspaceId,
            String rawStatus,
            int page,
            int size
    ) {
        authorizationService.requirePermission(actorUserId, workspaceId, AnalyticsPermissions.EXPORT);
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidAnalyticsRequestException("page/size are out of range.");
        }
        Pageable pageable = PageRequest.of(page, size,
                Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")));
        if (rawStatus == null || rawStatus.isBlank()) {
            return jobRepository.findAllByWorkspaceId(workspaceId, pageable).map(Job::from);
        }
        ExportJobStatus status;
        try {
            status = ExportJobStatus.valueOf(rawStatus.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new InvalidAnalyticsRequestException("status is invalid.");
        }
        return jobRepository.findAllByWorkspaceIdAndStatus(workspaceId, status, pageable).map(Job::from);
    }

    @Transactional(readOnly = true)
    public Job getExport(UUID actorUserId, UUID workspaceId, UUID exportId) {
        authorizationService.requirePermission(actorUserId, workspaceId, AnalyticsPermissions.EXPORT);
        ExportJob job = jobRepository.findByIdAndWorkspaceId(exportId, workspaceId)
                .orElseThrow(AnalyticsExportNotFoundException::new);
        return Job.from(job);
    }

    @Transactional
    public Download download(UUID actorUserId, UUID workspaceId, UUID exportId) {
        workspaceLookup.lockForUpdate(workspaceId)
                .orElseThrow(WorkspaceAccessDeniedException::new);
        authorizationService.requirePermissionForUpdate(
                actorUserId, workspaceId, AnalyticsPermissions.EXPORT);
        ExportJob job = jobRepository.findByIdAndWorkspaceId(exportId, workspaceId)
                .orElseThrow(AnalyticsExportNotFoundException::new);

        if (job.getStatus() == ExportJobStatus.QUEUED || job.getStatus() == ExportJobStatus.RUNNING) {
            throw new AnalyticsExportNotReadyException();
        }
        if (job.getStatus() == ExportJobStatus.FAILED) {
            throw new AnalyticsExportFailedException();
        }
        if (job.getStatus() == ExportJobStatus.EXPIRED) {
            throw new AnalyticsExportExpiredException();
        }
        Instant now = Instant.now();
        if (job.getExpiresAt() != null && !job.getExpiresAt().isAfter(now)) {
            // lazy expiry in an independent transaction (the outer tx rolls back when we throw)
            stateService.expire(workspaceId, exportId);
            throw new AnalyticsExportExpiredException();
        }
        if (!fileStore.exists(job.getFileRef())) {
            throw new AnalyticsExportFailedException();
        }
        byte[] content = fileStore.read(job.getFileRef());
        job.incrementDownloaded();
        jobRepository.saveAndFlush(job);

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("rowCount", job.getRowCount() == null ? 0 : job.getRowCount());
        auditLogService.recordSuccess(
                actorUserId, workspaceId, "ANALYTICS_EXPORT_DOWNLOADED",
                "ANALYTICS_EXPORT", job.getId().toString(), metadata);

        ExportParams params = ExportParams.from(job.getParams());
        String filename = "analytics-" + job.getReportType().name().toLowerCase(Locale.ROOT)
                + "-" + params.dateFrom() + "_" + params.dateTo() + ".csv";
        return new Download(filename, content, "text/csv; charset=utf-8");
    }

    private static ExportReportType parseReportType(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new InvalidAnalyticsRequestException("reportType is required.");
        }
        try {
            return ExportReportType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new InvalidAnalyticsRequestException("reportType is invalid.");
        }
    }

    private static Map<String, Object> validateParams(Map<String, Object> raw) {
        if (raw == null) {
            throw new InvalidAnalyticsRequestException("params is required.");
        }
        for (String key : raw.keySet()) {
            if (!PARAM_KEYS.contains(key)) {
                throw new InvalidAnalyticsRequestException("params contains an unsupported key.");
            }
        }
        ExportParams parsed = ExportParams.from(raw);
        Map<String, Object> normalized = new LinkedHashMap<>();
        normalized.put("dateFrom", parsed.dateFrom().toString());
        normalized.put("dateTo", parsed.dateTo().toString());
        if (parsed.currency() != null) {
            normalized.put("currency", parsed.currency());
        }
        if (normalized.toString().getBytes(StandardCharsets.UTF_8).length > 4096) {
            throw new InvalidAnalyticsRequestException("params is too large.");
        }
        return normalized;
    }

    private static String digest(ExportReportType reportType, Map<String, Object> params) {
        String canonical = reportType.name() + "|" + new java.util.TreeMap<>(params);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}
