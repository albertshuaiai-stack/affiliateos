package com.affiliateos.backend.campaign.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record CreatePlacementRequest(
        @NotNull
        UUID sourceId,
        @NotBlank
        @Size(max = 160)
        String name,
        @NotBlank
        String placementType,
        @Size(max = 255)
        String externalPlacementId,
        String country
) {
}
