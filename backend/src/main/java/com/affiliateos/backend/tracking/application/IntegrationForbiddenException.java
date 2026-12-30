package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

/** 403 for an authenticated integration token whose account is not allowed to push. */
public class IntegrationForbiddenException extends RuntimeException implements ErrorCodeCarrier {

    public IntegrationForbiddenException() {
        super("Integration account is not allowed to perform this action.");
    }

    @Override
    public String code() {
        return "INTEGRATION_FORBIDDEN";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.FORBIDDEN;
    }

    @Override
    public String title() {
        return "Integration forbidden";
    }
}
