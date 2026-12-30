package com.affiliateos.backend.affiliate.web;

import jakarta.validation.constraints.NotNull;

import java.util.Map;

public record PutNetworkAccountCredentialsRequest(
        @NotNull
        Map<String, Object> credentials
) {
}
