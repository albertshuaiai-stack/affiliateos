package com.affiliateos.backend.tracking.domain;

public enum WebhookProcessingStatus {
    RECEIVED,
    PROCESSED,
    DUPLICATE,
    UNMATCHED,
    IGNORED,
    FAILED;

    public boolean isTerminal() {
        return this != RECEIVED;
    }
}
