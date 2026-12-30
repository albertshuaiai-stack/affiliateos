package com.affiliateos.backend.campaign.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateAdGroupRequest(
        @NotBlank
        @Size(max = 160)
        String name
) {
}
