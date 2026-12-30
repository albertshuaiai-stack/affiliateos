package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.domain.CampaignMetric;
import com.affiliateos.backend.analytics.domain.DailyMetric;
import com.affiliateos.backend.analytics.domain.ExportJob;
import com.affiliateos.backend.analytics.domain.ExportJobStatus;
import com.affiliateos.backend.analytics.domain.ExportReportType;
import com.affiliateos.backend.analytics.infrastructure.CampaignMetricRepository;
import com.affiliateos.backend.analytics.infrastructure.DailyMetricRepository;
import com.affiliateos.backend.analytics.infrastructure.ExportJobRepository;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Export worker (4.10.6). Phase A: a built-in Spring scheduler (design Q16)
 * polls QUEUED jobs (oldest first, up to 20 per tick), claims each via the
 * job state service (QUEUED -> RUNNING in its own transaction), renders the
 * CSV outside any holding transaction, writes it to the local ExportFileStore
 * and commits SUCCEEDED (expires_at = finished_at + file TTL, default 7 days)
 * or FAILED. It also marks SUCCEEDED jobs EXPIRED when expires_at has passed
 * and deletes their files (job metadata is kept). The scheduler can be turned
 * off with {@code affiliateos.analytics.export.worker-enabled=false}; tests
 * call {@link #processPending()} directly for deterministic runs.
 *
 * <p>Failure policy: no automatic retry - the client submits a new export.
 * Row limit (default 200 000) -> FAILED ROW_LIMIT_EXCEEDED. Errors are
 * sanitised (code + exception class name only, no payload/data).</p>
 */
@Component
public class AnalyticsExportWorker {

    private static final int BATCH = 20;

    private final ExportJobRepository jobRepository;
    private final AnalyticsExportJobStateService stateService;
    private final LocalExportFileStore fileStore;
    private final DailyMetricRepository dailyMetricRepository;
    private final CampaignMetricRepository campaignMetricRepository;
    private final AnalyticsDataStateEvaluator dataStateEvaluator;
    private final AnalyticsExportProperties properties;

    public AnalyticsExportWorker(
            ExportJobRepository jobRepository,
            AnalyticsExportJobStateService stateService,
            LocalExportFileStore fileStore,
            DailyMetricRepository dailyMetricRepository,
            CampaignMetricRepository campaignMetricRepository,
            AnalyticsDataStateEvaluator dataStateEvaluator,
            AnalyticsExportProperties properties
    ) {
        this.jobRepository = jobRepository;
        this.stateService = stateService;
        this.fileStore = fileStore;
        this.dailyMetricRepository = dailyMetricRepository;
        this.campaignMetricRepository = campaignMetricRepository;
        this.dataStateEvaluator = dataStateEvaluator;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${affiliateos.analytics.export.worker-interval-ms:3000}")
    public void scheduledTick() {
        if (!properties.isWorkerEnabled()) {
            return;
        }
        try {
            processPending();
        } catch (RuntimeException ignored) {
            // the next tick retries pending work; errors never kill the scheduler
        }
    }

    /**
     * Processes queued export jobs (and expires overdue ones). Returns the
     * number of jobs claimed in this pass.
     */
    public int processPending() {
        int processed = 0;
        List<ExportJob> queued = jobRepository.findTop20ByStatusOrderByCreatedAtAsc(ExportJobStatus.QUEUED);
        for (ExportJob candidate : queued) {
            execute(candidate.getWorkspaceId(), candidate.getId());
            processed++;
        }
        expireOverdue();
        return processed;
    }

    public void expireOverdue() {
        Instant now = Instant.now();
        for (ExportJob candidate : jobRepository
                .findTop20ByStatusAndExpiresAtBeforeOrderByExpiresAtAsc(ExportJobStatus.SUCCEEDED, now)) {
            fileStore.delete(candidate.getFileRef());
            stateService.expire(candidate.getWorkspaceId(), candidate.getId());
        }
    }

    public void execute(UUID workspaceId, UUID jobId) {
        ExportJob job = stateService.claim(workspaceId, jobId);
        if (job == null) {
            return;
        }
        try {
            ExportParams params = ExportParams.from(job.getParams());
            List<DailyMetric> dailyRows = List.of();
            List<CampaignMetric> campaignRows = List.of();
            Set<String> flags = new TreeSet<>();
            Set<LocalDate> dataDays = new TreeSet<>();
            long pendingConversions = 0;
            int rowCount;
            if (job.getReportType() == ExportReportType.OVERVIEW_TREND) {
                dailyRows = dailyMetricRepository
                        .findAllByWorkspaceIdAndMetricDateBetweenOrderByMetricDateAscCurrencyAsc(
                                workspaceId, params.dateFrom(), params.dateTo());
                if (params.currency() != null) {
                    String currency = params.currency();
                    dailyRows = dailyRows.stream()
                            .filter(row -> currency.equals(row.getCurrency())).toList();
                }
                for (DailyMetric row : dailyRows) {
                    flags.addAll(row.getFlags());
                    dataDays.add(row.getMetricDate());
                    pendingConversions += row.getConversionsPending();
                }
                rowCount = dailyRows.size();
            } else {
                campaignRows = campaignMetricRepository
                        .findAllByWorkspaceIdAndMetricDateBetweenOrderByMetricDateAscCurrencyAsc(
                                workspaceId, params.dateFrom(), params.dateTo());
                if (params.currency() != null) {
                    String currency = params.currency();
                    campaignRows = campaignRows.stream()
                            .filter(row -> currency.equals(row.getCurrency())).toList();
                }
                for (CampaignMetric row : campaignRows) {
                    flags.addAll(row.getFlags());
                    dataDays.add(row.getMetricDate());
                    pendingConversions += row.getConversionsPending();
                }
                rowCount = campaignRows.size();
            }
            if (rowCount > properties.getMaxRows()) {
                throw new IllegalStateException("ROW_LIMIT_EXCEEDED");
            }
            String dataState = dataStateEvaluator.evaluate(
                    workspaceId, flags, rowCount > 0, dataDays, pendingConversions);
            String disclosure = AnalyticsDisclosure.build(
                    params.dateFrom(), params.dateTo(), params.currency(), dataState, flags);
            byte[] csv = AnalyticsCsvWriter.build(
                    job.getReportType(), params, dataState, disclosure, dailyRows, campaignRows);
            String fileRef = fileStore.write(workspaceId, jobId, csv);
            Instant now = Instant.now();
            Instant expiresAt = now.plus(Duration.ofDays(properties.getFileTtlDays()));
            stateService.succeed(workspaceId, jobId, LocalExportFileStore.STORE_NAME,
                    fileRef, csv.length, rowCount, expiresAt);
        } catch (RuntimeException exception) {
            String code = "ROW_LIMIT_EXCEEDED".equals(exception.getMessage())
                    ? "ROW_LIMIT_EXCEEDED" : "EXPORT_FAILED";
            String message = exception.getMessage() == null || exception.getMessage().isBlank()
                    ? exception.getClass().getSimpleName() : exception.getMessage();
            stateService.fail(workspaceId, jobId, code, message);
        }
    }
}
