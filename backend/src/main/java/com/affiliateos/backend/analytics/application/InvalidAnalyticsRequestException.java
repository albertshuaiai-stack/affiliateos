package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class InvalidAnalyticsRequestException extends RuntimeException implements ErrorCodeCarrier {

    public InvalidAnalyticsRequestException() {
        super("One or more analytics request parameters are invalid.");
    }

    public InvalidAnalyticsRequestException(String message) {
        super(message == null || message.isBlank()
                ? "One or more analytics request parameters are invalid."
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
