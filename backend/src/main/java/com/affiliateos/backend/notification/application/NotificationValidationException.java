package com.affiliateos.backend.notification.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class NotificationValidationException
        extends RuntimeException
        implements ErrorCodeCarrier {

    public NotificationValidationException() {
        super("One or more notification fields are invalid.");
    }

    public NotificationValidationException(String message) {
        super(message == null || message.isBlank()
                ? "One or more notification fields are invalid."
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
