package com.affiliateos.backend.ai.application;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

/**
 * PB-3 AI metrics on the existing Micrometer registry (no alert thresholds are
 * configured in code; suggested thresholds live in the PB-3 record for ops).
 *
 * Counters are in-process event counters (reset on restart; aggregated by the
 * monitoring stack):
 *  - ai.tool.calls{tool,outcome}          tool calls that reached a terminal outcome
 *  - ai.callback.requests{outcome}        run callbacks (SUCCEEDED/FAILED/CANCELLED/TIMED_OUT/
 *                                         SCHEMA_INVALID/DUPLICATE/CONFLICT/INVALID/NOT_FOUND/ERROR)
 *  - ai.dispatch.events{outcome}          worker dispatch (DELIVERED/RETRY/EXHAUSTED/DEAD)
 *  - ai.usage.tokens{provider,model}      model tokens recorded by callbacks
 *  - ai.usage.records{provider,model}     usage rows recorded by callbacks
 *  - ai.decision.events{outcome}          CREATED/DUPLICATE/POLICY_REJECTED/ACCEPTED/HUMAN_REJECTED
 *  - ai.retention.runs{outcome}           DRY_RUN/CLEANED/FAILED
 *  - ai.retention.deleted.rows{table}     rows deleted by a cleanup run
 *  - ai.retention.duration (timer)
 *
 * Gauges are DB backlog snapshots refreshed by {@link AiMetricsCollector}:
 *  - ai.outbox.pending, ai.outbox.pending.oldest.age.seconds
 *  - ai.runs.running, ai.runs.running.oldest.age.seconds
 *  - ai.approvals.pending, ai.approvals.pending.oldest.age.seconds
 */
public class AiMetrics {

    private final MeterRegistry registry;
    private final AtomicLong outboxPending = new AtomicLong();
    private final AtomicLong outboxPendingOldestAgeSeconds = new AtomicLong();
    private final AtomicLong runsRunning = new AtomicLong();
    private final AtomicLong runsRunningOldestAgeSeconds = new AtomicLong();
    private final AtomicLong approvalsPending = new AtomicLong();
    private final AtomicLong approvalsPendingOldestAgeSeconds = new AtomicLong();

    public AiMetrics(MeterRegistry registry) {
        this.registry = registry;
        Gauge.builder("ai.outbox.pending", outboxPending, AtomicLong::get)
                .description("Pending AI outbox events")
                .register(registry);
        Gauge.builder("ai.outbox.pending.oldest.age.seconds", outboxPendingOldestAgeSeconds, AtomicLong::get)
                .description("Age of the oldest pending AI outbox event")
                .baseUnit("seconds")
                .register(registry);
        Gauge.builder("ai.runs.running", runsRunning, AtomicLong::get)
                .description("AI runs in status RUNNING")
                .register(registry);
        Gauge.builder("ai.runs.running.oldest.age.seconds", runsRunningOldestAgeSeconds, AtomicLong::get)
                .description("Age of the oldest RUNNING AI run")
                .baseUnit("seconds")
                .register(registry);
        Gauge.builder("ai.approvals.pending", approvalsPending, AtomicLong::get)
                .description("Pending AI approvals")
                .register(registry);
        Gauge.builder("ai.approvals.pending.oldest.age.seconds", approvalsPendingOldestAgeSeconds, AtomicLong::get)
                .description("Age of the oldest pending AI approval")
                .baseUnit("seconds")
                .register(registry);
    }

    // ------------------------------------------------------------- counters

    public void toolCall(String toolCode, String outcome) {
        registry.counter("ai.tool.calls", "tool", tag(toolCode), "outcome", tag(outcome)).increment();
    }

    public void callback(String outcome) {
        registry.counter("ai.callback.requests", "outcome", tag(outcome)).increment();
    }

    public void dispatch(String outcome) {
        registry.counter("ai.dispatch.events", "outcome", tag(outcome)).increment();
    }

    public void usage(String provider, String model, long totalTokens) {
        CounterTags tags = new CounterTags(tag(provider), tag(model));
        registry.counter("ai.usage.records", "provider", tags.provider(), "model", tags.model()).increment();
        if (totalTokens > 0) {
            registry.counter("ai.usage.tokens", "provider", tags.provider(), "model", tags.model())
                    .increment((double) totalTokens);
        }
    }

    public void decision(String outcome) {
        registry.counter("ai.decision.events", "outcome", tag(outcome)).increment();
    }

    public void retentionRun(String outcome) {
        registry.counter("ai.retention.runs", "outcome", tag(outcome)).increment();
    }

    public void retentionDeleted(String table, long rows) {
        if (rows > 0) {
            registry.counter("ai.retention.deleted.rows", "table", tag(table)).increment((double) rows);
        }
    }

    public void retentionDuration(Duration duration) {
        Timer.builder("ai.retention.duration")
                .description("Duration of an AI retention cleanup run")
                .register(registry)
                .record(duration);
    }

    // ---------------------------------------------------------- gauge values

    void updateBacklog(
            long outboxPendingCount,
            long outboxOldestAgeSeconds,
            long runsRunningCount,
            long runsOldestAgeSeconds,
            long approvalsPendingCount,
            long approvalsOldestAgeSeconds) {
        outboxPending.set(Math.max(0, outboxPendingCount));
        outboxPendingOldestAgeSeconds.set(Math.max(0, outboxOldestAgeSeconds));
        runsRunning.set(Math.max(0, runsRunningCount));
        runsRunningOldestAgeSeconds.set(Math.max(0, runsOldestAgeSeconds));
        approvalsPending.set(Math.max(0, approvalsPendingCount));
        approvalsPendingOldestAgeSeconds.set(Math.max(0, approvalsOldestAgeSeconds));
    }

    private static String tag(String value) {
        if (value == null) {
            return "unknown";
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return "unknown";
        }
        return trimmed.length() > 64 ? trimmed.substring(0, 64) : trimmed;
    }

    private record CounterTags(String provider, String model) {
    }
}
