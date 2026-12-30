package com.affiliateos.backend.affiliate.web;

import jakarta.validation.constraints.Size;

public record UpdateNetworkAccountRequest(
        @Size(max = 120)
        String label,
        @Size(max = 255)
        String externalAccountId,
        String status
) {
}
