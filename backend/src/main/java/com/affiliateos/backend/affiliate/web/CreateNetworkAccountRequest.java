package com.affiliateos.backend.affiliate.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record CreateNetworkAccountRequest(
        @NotNull
        UUID networkId,
        @NotBlank
        @Size(max = 120)
        String label,
        @Size(max = 255)
        String externalAccountId
) {
}
