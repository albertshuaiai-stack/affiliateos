package com.affiliateos.backend.integration.domain;

public enum SyncRunStatus {
    QUEUED,
    RUNNING,
    SUCCEEDED,
    PARTIAL,
    FAILED,
    CANCELLED
}
