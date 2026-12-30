package com.affiliateos.backend.automation.domain;

public enum OutboxEventStatus {
    PENDING,
    PROCESSING,
    DONE,
    FAILED,
    DEAD
}
