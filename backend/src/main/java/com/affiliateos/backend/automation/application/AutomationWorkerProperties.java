package com.affiliateos.backend.automation.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.UUID;

@ConfigurationProperties(prefix = "affiliateos.automation.worker")
public class AutomationWorkerProperties {

    private boolean enabled = false;
    private int batchSize = 20;
    private Duration lease = Duration.ofSeconds(60);
    private Duration heartbeatInterval = Duration.ofSeconds(20);
    private Duration tickInterval = Duration.ofSeconds(3);
    private int outboxMaxAttempts = 8;
    private Duration taskBackoffBase = Duration.ofSeconds(5);
    private Duration taskBackoffCap = Duration.ofSeconds(300);
    private Duration outboxBackoffBase = Duration.ofSeconds(5);
    private Duration outboxBackoffCap = Duration.ofSeconds(600);
    private double jitterRatio = 0.2;
    private Duration misfireGrace = Duration.ofSeconds(60);
    private String workerId = "worker-" + UUID.randomUUID();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getBatchSize() {
        return batchSize;
    }

    public void setBatchSize(int batchSize) {
        this.batchSize = batchSize;
    }

    public Duration getLease() {
        return lease;
    }

    public void setLease(Duration lease) {
        this.lease = lease;
    }

    public Duration getHeartbeatInterval() {
        return heartbeatInterval;
    }

    public void setHeartbeatInterval(Duration heartbeatInterval) {
        this.heartbeatInterval = heartbeatInterval;
    }

    public Duration getTickInterval() {
        return tickInterval;
    }

    public void setTickInterval(Duration tickInterval) {
        this.tickInterval = tickInterval;
    }

    public int getOutboxMaxAttempts() {
        return outboxMaxAttempts;
    }

    public void setOutboxMaxAttempts(int outboxMaxAttempts) {
        this.outboxMaxAttempts = outboxMaxAttempts;
    }

    public Duration getTaskBackoffBase() {
        return taskBackoffBase;
    }

    public void setTaskBackoffBase(Duration taskBackoffBase) {
        this.taskBackoffBase = taskBackoffBase;
    }

    public Duration getTaskBackoffCap() {
        return taskBackoffCap;
    }

    public void setTaskBackoffCap(Duration taskBackoffCap) {
        this.taskBackoffCap = taskBackoffCap;
    }

    public Duration getOutboxBackoffBase() {
        return outboxBackoffBase;
    }

    public void setOutboxBackoffBase(Duration outboxBackoffBase) {
        this.outboxBackoffBase = outboxBackoffBase;
    }

    public Duration getOutboxBackoffCap() {
        return outboxBackoffCap;
    }

    public void setOutboxBackoffCap(Duration outboxBackoffCap) {
        this.outboxBackoffCap = outboxBackoffCap;
    }

    public double getJitterRatio() {
        return jitterRatio;
    }

    public void setJitterRatio(double jitterRatio) {
        this.jitterRatio = jitterRatio;
    }

    public Duration getMisfireGrace() {
        return misfireGrace;
    }

    public void setMisfireGrace(Duration misfireGrace) {
        this.misfireGrace = misfireGrace;
    }

    public String getWorkerId() {
        return workerId;
    }

    public void setWorkerId(String workerId) {
        this.workerId = workerId;
    }
}
