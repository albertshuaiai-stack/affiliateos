package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

import java.util.List;
import java.util.Map;

/**
 * 400 for a metrics batch that cannot be accepted (all rows rejected or an
 * invalid batch envelope). Row-level errors are returned (row index / stable
 * code / field only - never a token or payload dump).
 */
public class MetricsValidationException extends RuntimeException implements ErrorCodeCarrier {

    private final List<MetricsPushResponse.RowError> errors;

    public MetricsValidationException(String message, List<MetricsPushResponse.RowError> errors) {
        super(message);
        this.errors = errors == null ? List.of() : List.copyOf(errors);
    }

    public List<MetricsPushResponse.RowError> errors() {
        return errors;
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

    @Override
    public Map<String, Object> properties() {
        return Map.of("errors", errors);
    }
}
