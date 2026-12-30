package com.affiliateos.backend.automation.domain;

import java.util.Locale;
import java.util.Optional;

/**
 * Unified automation error taxonomy (4.9 §6.7, P1-10). This is an internal
 * recovery classification; it never enters the public HTTP contract.
 */
public enum TaskErrorCategory {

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

    TaskErrorCategory(boolean defaultRetryable, boolean immediateDead) {
        this.defaultRetryable = defaultRetryable;
        this.immediateDead = immediateDead;
    }

    public boolean defaultRetryable() {
        return defaultRetryable;
    }

    public boolean immediateDead() {
        return immediateDead;
    }

    public static Optional<TaskErrorCategory> fromCode(String errorCode) {
        if (errorCode == null || errorCode.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(valueOf(errorCode.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    /**
     * Resolves whether an outcome may be retried: DATA_INTEGRITY_ERROR is
     * always terminal, other known categories cannot become more retryable
     * than their default, and unknown codes trust the handler's flag.
     */
    public static boolean effectiveRetryable(String errorCode, boolean declaredRetryable) {
        Optional<TaskErrorCategory> category = fromCode(errorCode);
        if (category.isEmpty()) {
            return declaredRetryable;
        }
        if (category.get().immediateDead) {
            return false;
        }
        return declaredRetryable && category.get().defaultRetryable;
    }
}
