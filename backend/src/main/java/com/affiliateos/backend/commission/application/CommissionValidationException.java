package com.affiliateos.backend.commission.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

import java.util.Map;

public class CommissionValidationException extends RuntimeException implements ErrorCodeCarrier {

    public CommissionValidationException() {
        super("The commission request is invalid.");
    }

    public CommissionValidationException(String message) {
        super(message);
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.BAD_REQUEST;
    }

    @Override
    public String code() {
        return "VALIDATION_FAILED";
    }

    @Override
    public String title() {
        return "Validation failed";
    }

    @Override
    public Map<String, Object> properties() {
        return Map.of();
    }
}
