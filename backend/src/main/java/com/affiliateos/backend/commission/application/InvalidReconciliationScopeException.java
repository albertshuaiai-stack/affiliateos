package com.affiliateos.backend.commission.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

import java.util.Map;

public class InvalidReconciliationScopeException extends RuntimeException implements ErrorCodeCarrier {

    public InvalidReconciliationScopeException() {
        super("The reconciliation scope is invalid.");
    }

    public InvalidReconciliationScopeException(String message) {
        super(message);
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String code() {
        return "INVALID_RECONCILIATION_SCOPE";
    }

    @Override
    public String title() {
        return "Conflict";
    }

    @Override
    public Map<String, Object> properties() {
        return Map.of();
    }
}
