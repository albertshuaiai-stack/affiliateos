package com.affiliateos.backend.commission.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

import java.util.Map;

public class SettlementAlreadyExistsException extends RuntimeException implements ErrorCodeCarrier {

    public SettlementAlreadyExistsException() {
        super("A settlement for this period already exists.");
    }

    public SettlementAlreadyExistsException(String message) {
        super(message);
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String code() {
        return "SETTLEMENT_ALREADY_EXISTS";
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
