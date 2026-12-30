package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.domain.ExportJob;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Response views for the 4.10.6 export APIs. The internal file location
 * (file_store / file_ref) is never exposed to clients - downloads always go
 * through GET /exports/{id}/download.
 */
public final class AnalyticsExportViews {

    private AnalyticsExportViews() {
    }

    public record Queued(UUID exportId, String status) {
    }

    public record Job(
            UUID exportId,
            String reportType,
            Map<String, Object> params,
            String status,
            Integer rowCount,
            Long fileSizeBytes,
            String errorCode,
            String errorMessage,
            Instant createdAt,
            Instant startedAt,
            Instant finishedAt,
            Instant expiresAt,
            int downloadedCount,
            UUID requestedBy
    ) {
        public static Job from(ExportJob job) {
            return new Job(
                    job.getId(), job.getReportType() == null ? null : job.getReportType().name(),
                    job.getParams(), job.getStatus() == null ? null : job.getStatus().name(),
                    job.getRowCount(), job.getFileSizeBytes(), job.getErrorCode(), job.getErrorMessage(),
                    job.getCreatedAt(), job.getStartedAt(), job.getFinishedAt(), job.getExpiresAt(),
                    job.getDownloadedCount(), job.getRequestedBy());
        }
    }

    public record Download(String filename, byte[] content, String contentType) {
    }
}
