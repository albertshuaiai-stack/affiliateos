package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class IntegrationAdapterNotAvailableException
        extends RuntimeException
        implements ErrorCodeCarrier {

    public IntegrationAdapterNotAvailableException() {
        super("No integration adapter is registered for this provider.");
    }

    @Override
    public String code() {
        return "INTEGRATION_ADAPTER_NOT_AVAILABLE";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String title() {
        return "Integration adapter not available";
    }
}
