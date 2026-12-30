package com.affiliateos.backend.campaign.web;

import jakarta.validation.constraints.Size;

public record UpdateAdGroupRequest(
        @Size(max = 160)
        String name,
        String status
) {
}
