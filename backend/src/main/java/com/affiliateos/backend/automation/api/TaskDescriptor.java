package com.affiliateos.backend.automation.api;

import java.time.Duration;

public record TaskDescriptor(
        String taskType,
        String description,
        boolean idempotent,
        int maxAttempts,
        Duration timeout
) {
}
