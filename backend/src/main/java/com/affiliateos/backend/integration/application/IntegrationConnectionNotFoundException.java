package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class IntegrationConnectionNotFoundException
        extends RuntimeException
        implements ErrorCodeCarrier {

    public IntegrationConnectionNotFoundException() {
        super("The integration connection was not found.");
    }

    @Override
    public String code() {
        return "INTEGRATION_CONNECTION_NOT_FOUND";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.NOT_FOUND;
    }

    @Override
    public String title() {
        return "Integration connection not found";
    }
}
