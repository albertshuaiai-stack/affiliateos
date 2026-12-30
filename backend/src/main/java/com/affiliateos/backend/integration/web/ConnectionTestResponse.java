package com.affiliateos.backend.integration.web;

import com.affiliateos.backend.integration.application.ConnectionTestResult;

public record ConnectionTestResponse(
        boolean ok,
        String errorCode,
        Long latencyMs
) {

    public static ConnectionTestResponse from(ConnectionTestResult result) {
        return new ConnectionTestResponse(
                result.ok(),
                result.errorCode(),
                result.latencyMs()
        );
    }
}
