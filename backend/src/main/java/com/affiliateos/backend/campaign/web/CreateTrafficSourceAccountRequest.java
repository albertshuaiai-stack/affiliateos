package com.affiliateos.backend.campaign.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateTrafficSourceAccountRequest(
        String trafficSourceCode,
        @NotBlank
        String externalAccountId,
        @NotBlank
        @Size(max = 120)
        String name,
        @NotBlank
        String currency,
        @NotBlank
        @Size(max = 64)
        String timezone
) {
}
