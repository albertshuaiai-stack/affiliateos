package com.affiliateos.backend.commission.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

import java.util.Map;

public class AsOfOutOfRangeException extends RuntimeException implements ErrorCodeCarrier {

    public AsOfOutOfRangeException() {
        super("asOf is out of the allowed range.");
    }

    public AsOfOutOfRangeException(String message) {
        super(message);
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.BAD_REQUEST;
    }

    @Override
    public String code() {
        return "AS_OF_OUT_OF_RANGE";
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
