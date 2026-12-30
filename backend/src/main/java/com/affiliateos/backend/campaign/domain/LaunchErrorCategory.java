package com.affiliateos.backend.campaign.domain;

import java.util.Locale;
import java.util.Optional;

/**
 * Unified automation error taxonomy (4.9 §6.7) as used by launch task results
 * (campaign module keeps its own copy to stay independent of automation internals).
 */
public enum LaunchErrorCategory {
    VALIDATION_ERROR(false, false),
    AUTHENTICATION_ERROR(false, false),
    AUTHORIZATION_ERROR(false, false),
    CONFLICT(false, false),
    RATE_LIMITED(true, false),
    PROVIDER_ERROR(true, false),
    TIMEOUT(true, false),
    TRANSIENT_FAILURE(true, false),
    PERMANENT_FAILURE(false, false),
    DATA_INTEGRITY_ERROR(false, true);

    private final boolean defaultRetryable;
    private final boolean immediateDead;

    LaunchErrorCategory(boolean defaultRetryable, boolean immediateDead) {
        this.defaultRetryable = defaultRetryable;
        this.immediateDead = immediateDead;
    }

    public boolean defaultRetryable() {
        return defaultRetryable;
    }

    public boolean immediateDead() {
        return immediateDead;
    }

    public static Optional<LaunchErrorCategory> fromCode(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(valueOf(code.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    public static boolean retryable(String categoryCode) {
        return fromCode(categoryCode).map(LaunchErrorCategory::defaultRetryable).orElse(false);
    }
}
