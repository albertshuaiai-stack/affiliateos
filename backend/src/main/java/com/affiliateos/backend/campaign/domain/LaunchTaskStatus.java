package com.affiliateos.backend.campaign.domain;

public enum LaunchTaskStatus {
    QUEUED,
    CLAIMED,
    EXECUTING,
    SUCCEEDED,
    FAILED,
    DEAD,
    CANCELLED
}
