package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class InvalidIntegrationRequestException
        extends RuntimeException
        implements ErrorCodeCarrier {

    public InvalidIntegrationRequestException() {
        super("One or more request fields are invalid.");
    }

    public InvalidIntegrationRequestException(String message) {
        super(message == null || message.isBlank()
                ? "One or more request fields are invalid."
                : message);
    }

    @Override
    public String code() {
        return "VALIDATION_FAILED";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.BAD_REQUEST;
    }

    @Override
    public String title() {
        return "Validation failed";
    }
}
