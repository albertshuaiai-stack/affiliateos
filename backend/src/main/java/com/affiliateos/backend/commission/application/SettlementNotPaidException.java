package com.affiliateos.backend.commission.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

import java.util.Map;

public class SettlementNotPaidException extends RuntimeException implements ErrorCodeCarrier {

    public SettlementNotPaidException() {
        super("The settlement is not fully paid.");
    }

    public SettlementNotPaidException(String message) {
        super(message);
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String code() {
        return "SETTLEMENT_NOT_PAID";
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
