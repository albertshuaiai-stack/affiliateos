package com.affiliateos.backend.affiliate.web;

import jakarta.validation.constraints.Size;

public record UpdateProgramRequest(
        @Size(max = 200)
        String name,
        @Size(max = 200)
        String advertiserName,
        @Size(max = 2048)
        String programUrl,
        String status
) {
}
