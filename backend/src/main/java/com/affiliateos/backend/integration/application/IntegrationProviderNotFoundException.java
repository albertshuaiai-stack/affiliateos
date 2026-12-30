package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class IntegrationProviderNotFoundException
        extends RuntimeException
        implements ErrorCodeCarrier {

    public IntegrationProviderNotFoundException() {
        super("The integration provider was not found.");
    }

    @Override
    public String code() {
        return "INTEGRATION_PROVIDER_NOT_FOUND";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.NOT_FOUND;
    }

    @Override
    public String title() {
        return "Integration provider not found";
    }
}
