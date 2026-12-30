package com.affiliateos.backend.affiliate.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record CreateProgramRequest(
        @NotNull
        UUID networkAccountId,
        @NotBlank
        @Size(max = 200)
        String name,
        @Size(max = 255)
        String externalProgramId,
        @Size(max = 200)
        String advertiserName,
        @Size(max = 2048)
        String programUrl,
        String status
) {
}
