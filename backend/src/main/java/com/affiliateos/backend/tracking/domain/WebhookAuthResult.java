package com.affiliateos.backend.tracking.domain;

public enum WebhookAuthResult {
    OK,
    BAD_TOKEN,
    BAD_SIGNATURE,
    REPLAY
}
