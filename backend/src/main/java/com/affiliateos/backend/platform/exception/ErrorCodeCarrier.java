package com.affiliateos.backend.platform.exception;

import org.springframework.http.HttpStatusCode;

import java.util.Map;

/**
 * Error contract for new modules (R4-03 / M1). Business exceptions implement
 * this interface; ApiExceptionHandler converts them to ProblemDetail responses
 * with a stable code and no-store headers, so platform no longer imports
 * module-specific exception classes.
 */
public interface ErrorCodeCarrier {

    String code();

    HttpStatusCode status();

    default String title() {
        return null;
    }

    default Map<String, Object> properties() {
        return Map.of();
    }
}
