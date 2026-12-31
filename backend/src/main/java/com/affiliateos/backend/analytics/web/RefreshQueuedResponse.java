package com.affiliateos.backend.analytics.web;

import java.util.UUID;

public record RefreshQueuedResponse(
        UUID refreshRunId,
        String status
) {
}
