package com.affiliateos.backend.tracking.web;

import com.affiliateos.backend.tracking.application.MetricsValidationException;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Module-local 400 for metrics batches that were rejected (all rows invalid or an
 * invalid envelope). The platform ErrorCodeCarrier handler only propagates scalar
 * properties, so the structured row errors list is rendered here (row index /
 * stable code / field only; never a token or payload dump).
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class MetricsExceptionHandler {

    @ExceptionHandler(MetricsValidationException.class)
    public ResponseEntity<ProblemDetail> handleMetricsValidation(MetricsValidationException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                exception.getMessage() == null || exception.getMessage().isBlank()
                        ? "The metrics batch was rejected." : exception.getMessage());
        problem.setTitle("Validation failed");
        problem.setProperty("code", exception.code());
        problem.setProperty("errors", exception.errors());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .header("Cache-Control", "no-store")
                .header("Pragma", "no-cache")
                .body(problem);
    }
}
