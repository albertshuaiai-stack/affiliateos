package com.affiliateos.backend.commission.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

import java.util.Map;

public class PayoutExceedsSettlementException extends RuntimeException implements ErrorCodeCarrier {

    public PayoutExceedsSettlementException() {
        super("The payout exceeds the outstanding settlement amount.");
    }

    public PayoutExceedsSettlementException(String message) {
        super(message);
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String code() {
        return "PAYOUT_EXCEEDS_SETTLEMENT";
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
