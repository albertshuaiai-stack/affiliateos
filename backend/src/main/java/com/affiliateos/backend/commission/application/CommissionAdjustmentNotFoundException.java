package com.affiliateos.backend.commission.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

import java.util.Map;

public class CommissionAdjustmentNotFoundException extends RuntimeException implements ErrorCodeCarrier {

    public CommissionAdjustmentNotFoundException() {
        super("The commission adjustment was not found.");
    }

    public CommissionAdjustmentNotFoundException(String message) {
        super(message);
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.NOT_FOUND;
    }

    @Override
    public String code() {
        return "COMMISSION_ADJUSTMENT_NOT_FOUND";
    }

    @Override
    public String title() {
        return "Not found";
    }

    @Override
    public Map<String, Object> properties() {
        return Map.of();
    }
}
