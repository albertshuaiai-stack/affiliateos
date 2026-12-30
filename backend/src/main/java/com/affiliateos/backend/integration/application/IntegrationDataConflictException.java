package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class IntegrationDataConflictException
        extends RuntimeException
        implements ErrorCodeCarrier {

    public IntegrationDataConflictException() {
        super("The request conflicts with existing integration data.");
    }

    @Override
    public String code() {
        return "DATA_CONFLICT";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String title() {
        return "Data conflict";
    }
}
