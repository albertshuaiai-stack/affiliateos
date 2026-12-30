package com.affiliateos.backend.campaign.web;

import jakarta.validation.constraints.Size;

public record UpdatePlacementRequest(
        @Size(max = 160)
        String name,
        @Size(max = 255)
        String externalPlacementId,
        String country,
        String status
) {
}
