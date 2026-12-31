package com.affiliateos.backend.analytics.domain;

public enum RefreshTriggerType {
    SCHEDULED_INCREMENTAL,
    SCHEDULED_NIGHTLY,
    MANUAL,
    BACKFILL,
    EVENT
}
