package com.affiliateos.backend.usage.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class UsageValidationException
        extends RuntimeException
        implements ErrorCodeCarrier {

    public UsageValidationException() {
        super("One or more usage fields are invalid.");
    }

    public UsageValidationException(String message) {
        super(message == null || message.isBlank()
                ? "One or more usage fields are invalid."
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
