package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class IntegrationCredentialNotFoundException
        extends RuntimeException
        implements ErrorCodeCarrier {

    public IntegrationCredentialNotFoundException() {
        super("The integration credential was not found.");
    }

    @Override
    public String code() {
        return "INTEGRATION_CREDENTIAL_NOT_FOUND";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.NOT_FOUND;
    }

    @Override
    public String title() {
        return "Integration credential not found";
    }
}
