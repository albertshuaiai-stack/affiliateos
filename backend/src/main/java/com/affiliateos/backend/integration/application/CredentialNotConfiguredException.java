package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class CredentialNotConfiguredException
        extends RuntimeException
        implements ErrorCodeCarrier {

    public CredentialNotConfiguredException() {
        super("The integration connection has no active credential configured.");
    }

    @Override
    public String code() {
        return "CREDENTIAL_NOT_CONFIGURED";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String title() {
        return "Credential not configured";
    }
}
