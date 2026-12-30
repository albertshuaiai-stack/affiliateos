package com.affiliateos.backend.notification.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record UpdateNotificationPreferenceRequest(
        UUID workspaceId,
        @NotBlank String category,
        @NotNull Boolean emailEnabled,
        @NotNull Boolean inAppEnabled
) {
}
