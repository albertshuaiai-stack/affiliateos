package com.affiliateos.backend.notification.web;

import java.util.UUID;

public record MarkAllReadRequest(
        UUID workspaceId
) {
}
