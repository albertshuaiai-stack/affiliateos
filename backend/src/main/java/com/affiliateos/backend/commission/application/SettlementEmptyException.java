package com.affiliateos.backend.commission.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

import java.util.Map;

public class SettlementEmptyException extends RuntimeException implements ErrorCodeCarrier {

    public SettlementEmptyException() {
        super("The settlement has no eligible transactions.");
    }

    public SettlementEmptyException(String message) {
        super(message);
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String code() {
        return "SETTLEMENT_EMPTY";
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
