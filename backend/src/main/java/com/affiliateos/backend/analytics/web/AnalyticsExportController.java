package com.affiliateos.backend.analytics.web;

import com.affiliateos.backend.analytics.application.AnalyticsExportService;
import com.affiliateos.backend.analytics.application.AnalyticsExportViews.Download;
import com.affiliateos.backend.analytics.application.AnalyticsExportViews.Job;
import com.affiliateos.backend.analytics.application.AnalyticsExportViews.Queued;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;

import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * 4.10.6 export endpoints (design §5.1): POST /exports (202 {exportId,status}
 * for a QUEUED async job; Idempotency-Key supported; 429 quota), GET /exports
 * (page/size/status), GET /exports/{id} (no file_ref), GET
 * /exports/{id}/download (text/csv; charset=utf-8, Content-Disposition
 * attachment, no-store; 409 not ready / failed / expired). All require
 * analytics:export (OWNER/ADMIN only); every response is no-store.
 */
@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/analytics")
public class AnalyticsExportController {

    private final AnalyticsExportService exportService;

    public AnalyticsExportController(AnalyticsExportService exportService) {
        this.exportService = exportService;
    }

    @PostMapping("/exports")
    public ResponseEntity<Queued> createExport(
            @PathVariable UUID workspaceId,
            @RequestBody(required = false) ExportRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Queued queued = exportService.requestExport(
                resolveUserId(jwt), workspaceId,
                request == null ? null : request.reportType(),
                request == null ? null : request.params(),
                idempotencyKey);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(queued);
    }

    @GetMapping("/exports")
    public ResponseEntity<ExportJobPageResponse> listExports(
            @PathVariable UUID workspaceId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Page<Job> jobs = exportService.listExports(resolveUserId(jwt), workspaceId, status, page, size);
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(ExportJobPageResponse.from(jobs));
    }

    @GetMapping("/exports/{exportId}")
    public ResponseEntity<Job> getExport(
            @PathVariable UUID workspaceId,
            @PathVariable UUID exportId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(exportService.getExport(resolveUserId(jwt), workspaceId, exportId));
    }

    @GetMapping("/exports/{exportId}/download")
    public ResponseEntity<byte[]> downloadExport(
            @PathVariable UUID workspaceId,
            @PathVariable UUID exportId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        Download download = exportService.download(resolveUserId(jwt), workspaceId, exportId);
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .header("Content-Type", "text/csv; charset=utf-8")
                .header("Content-Disposition", "attachment; filename=\"" + download.filename() + "\"")
                .body(download.content());
    }

    private static UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
