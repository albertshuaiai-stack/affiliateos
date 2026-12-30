package com.affiliateos.backend.audit.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class InvalidAuditQueryException
        extends RuntimeException
        implements ErrorCodeCarrier {

    public InvalidAuditQueryException() {
        super("One or more audit query parameters are invalid.");
    }

    public InvalidAuditQueryException(String message) {
        super(message == null || message.isBlank()
                ? "One or more audit query parameters are invalid."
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
