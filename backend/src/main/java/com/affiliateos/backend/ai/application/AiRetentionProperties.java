package com.affiliateos.backend.ai.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * PB-3 AI retention / cleanup settings (off by default; dry-run by default).
 *
 * Agreed with ops/product (2027-01-02): steps/usage 90 days, terminal runs 365
 * days, DELIVERED outbox events 30 days; decisions, audit_logs and agent_tasks
 * are NEVER auto-deleted. Cleanup runs off-peak, deletes at most batchSize rows
 * per statement (<=1000), is single-instance/mutex guarded, only touches AI
 * tables, and is a no-op unless enabled=true. dryRun=true (default) only counts
 * and audits/reports the counts without deleting anything.
 */
@ConfigurationProperties(prefix = "affiliateos.ai.retention")
public class AiRetentionProperties {

    private boolean enabled = false;
    private boolean dryRun = true;
    private int stepsDays = 90;
    private int usageDays = 90;
    private int outboxDoneDays = 30;
    private int runsDays = 365;
    private int batchSize = 1000;
    private int maxBatchesPerTable = 1000;
    /** Time budget for one cleanup run (4.8.8 P2 ④); batches stop when exceeded. */
    private long maxRunMillis = 240_000L;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isDryRun() {
        return dryRun;
    }

    public void setDryRun(boolean dryRun) {
        this.dryRun = dryRun;
    }

    public int getStepsDays() {
        return stepsDays;
    }

    public void setStepsDays(int stepsDays) {
        this.stepsDays = stepsDays;
    }

    public int getUsageDays() {
        return usageDays;
    }

    public void setUsageDays(int usageDays) {
        this.usageDays = usageDays;
    }

    public int getOutboxDoneDays() {
        return outboxDoneDays;
    }

    public void setOutboxDoneDays(int outboxDoneDays) {
        this.outboxDoneDays = outboxDoneDays;
    }

    public int getRunsDays() {
        return runsDays;
    }

    public void setRunsDays(int runsDays) {
        this.runsDays = runsDays;
    }

    public int getBatchSize() {
        return batchSize;
    }

    public void setBatchSize(int batchSize) {
        this.batchSize = batchSize;
    }

    public int getMaxBatchesPerTable() {
        return maxBatchesPerTable;
    }

    public void setMaxBatchesPerTable(int maxBatchesPerTable) {
        this.maxBatchesPerTable = maxBatchesPerTable;
    }

    /** Hard cap: batch <= 1000 and >= 1. */
    public int safeBatchSize() {
        return Math.min(Math.max(batchSize, 1), 1000);
    }

    /** Hard cap on batches per table per run (prevents unbounded runs). */
    public int safeMaxBatchesPerTable() {
        return Math.min(Math.max(maxBatchesPerTable, 1), 10_000);
    }

    public long getMaxRunMillis() {
        return maxRunMillis;
    }

    public void setMaxRunMillis(long maxRunMillis) {
        this.maxRunMillis = maxRunMillis;
    }

    /** Hard cap: 1ms .. 1h per run (stops further batches when exceeded). */
    public long safeMaxRunMillis() {
        return Math.min(Math.max(maxRunMillis, 1L), 3_600_000L);
    }

    public static int effectiveDays(int value, int fallback) {
        return value < 1 ? fallback : value;
    }
}
