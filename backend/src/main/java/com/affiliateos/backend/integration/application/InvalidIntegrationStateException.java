package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class InvalidIntegrationStateException
        extends RuntimeException
        implements ErrorCodeCarrier {

    public InvalidIntegrationStateException() {
        super("The integration cannot be changed in its current state.");
    }

    @Override
    public String code() {
        return "INVALID_INTEGRATION_STATE";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String title() {
        return "Invalid integration state";
    }
}
