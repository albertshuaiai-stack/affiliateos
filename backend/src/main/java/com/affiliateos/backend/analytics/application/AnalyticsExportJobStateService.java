package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.domain.ExportJob;
import com.affiliateos.backend.analytics.domain.ExportJobStatus;
import com.affiliateos.backend.analytics.infrastructure.ExportJobRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Short independent transactions for the export job lifecycle (claim /
 * succeed / fail / expire) so the CSV generation runs outside any holding
 * transaction and state changes are committed per transition. Only a QUEUED
 * job can be claimed (single worker).
 */
@Service
public class AnalyticsExportJobStateService {

    private final ExportJobRepository jobRepository;

    public AnalyticsExportJobStateService(ExportJobRepository jobRepository) {
        this.jobRepository = jobRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ExportJob claim(UUID workspaceId, UUID jobId) {
        ExportJob job = jobRepository.findByIdAndWorkspaceId(jobId, workspaceId).orElse(null);
        if (job == null || job.getStatus() != ExportJobStatus.QUEUED) {
            return null;
        }
        job.markRunning(Instant.now());
        return jobRepository.saveAndFlush(job);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ExportJob succeed(
            UUID workspaceId,
            UUID jobId,
            String fileStore,
            String fileRef,
            long fileSizeBytes,
            int rowCount,
            Instant expiresAt
    ) {
        ExportJob job = jobRepository.findByIdAndWorkspaceId(jobId, workspaceId)
                .orElseThrow(AnalyticsExportNotFoundException::new);
        if (job.getStatus() == ExportJobStatus.RUNNING) {
            job.markSucceeded(fileStore, fileRef, fileSizeBytes, rowCount, expiresAt, Instant.now());
            return jobRepository.saveAndFlush(job);
        }
        return job;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ExportJob fail(UUID workspaceId, UUID jobId, String errorCode, String errorMessage) {
        ExportJob job = jobRepository.findByIdAndWorkspaceId(jobId, workspaceId)
                .orElseThrow(AnalyticsExportNotFoundException::new);
        if (job.getStatus() == ExportJobStatus.QUEUED || job.getStatus() == ExportJobStatus.RUNNING) {
            job.markFailed(errorCode, errorMessage, Instant.now());
            return jobRepository.saveAndFlush(job);
        }
        return job;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ExportJob expire(UUID workspaceId, UUID jobId) {
        ExportJob job = jobRepository.findByIdAndWorkspaceId(jobId, workspaceId).orElse(null);
        if (job != null && job.getStatus() == ExportJobStatus.SUCCEEDED) {
            job.markExpired(Instant.now());
            return jobRepository.saveAndFlush(job);
        }
        return job;
    }
}
