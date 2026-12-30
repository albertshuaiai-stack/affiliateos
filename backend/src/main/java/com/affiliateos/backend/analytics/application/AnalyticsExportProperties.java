package com.affiliateos.backend.analytics.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Analytics export knobs (prefix {@code affiliateos.analytics.export}).
 * Defaults follow 4.10 §8: file TTL 7 days, per-workspace daily quota 20
 * new jobs, at most 2 jobs RUNNING per workspace at once, max 200 000 rows
 * per file (400 above). Files are written to a local directory in Phase A
 * ({@code dir}; empty = ${java.io.tmpdir}/affiliateos-analytics-exports);
 * the worker scheduler is enabled by default (tests can disable it and call
 * the worker directly).
 */
@ConfigurationProperties(prefix = "affiliateos.analytics.export")
public class AnalyticsExportProperties {

    private String dir = "";
    private long fileTtlDays = 7;
    private int maxRows = 200_000;
    private int dailyQuota = 20;
    private int maxConcurrentPerWorkspace = 2;
    private boolean workerEnabled = true;

    public String getDir() {
        return dir;
    }

    public void setDir(String dir) {
        this.dir = dir == null ? "" : dir;
    }

    public long getFileTtlDays() {
        return fileTtlDays;
    }

    public void setFileTtlDays(long fileTtlDays) {
        this.fileTtlDays = fileTtlDays;
    }

    public int getMaxRows() {
        return maxRows;
    }

    public void setMaxRows(int maxRows) {
        this.maxRows = maxRows;
    }

    public int getDailyQuota() {
        return dailyQuota;
    }

    public void setDailyQuota(int dailyQuota) {
        this.dailyQuota = dailyQuota;
    }

    public int getMaxConcurrentPerWorkspace() {
        return maxConcurrentPerWorkspace;
    }

    public void setMaxConcurrentPerWorkspace(int maxConcurrentPerWorkspace) {
        this.maxConcurrentPerWorkspace = maxConcurrentPerWorkspace;
    }

    public boolean isWorkerEnabled() {
        return workerEnabled;
    }

    public void setWorkerEnabled(boolean workerEnabled) {
        this.workerEnabled = workerEnabled;
    }
}
