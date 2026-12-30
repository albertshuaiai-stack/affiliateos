package com.affiliateos.backend.campaign.web;

import jakarta.validation.constraints.NotBlank;

import java.util.UUID;

public record CreateLaunchTaskRequest(
        @NotBlank
        String action,
        UUID trafficSourceAccountId,
        UUID adGroupId
) {
}
