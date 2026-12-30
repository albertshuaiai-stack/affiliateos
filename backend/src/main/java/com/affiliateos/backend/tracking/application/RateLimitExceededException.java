package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class RateLimitExceededException extends RuntimeException implements ErrorCodeCarrier {

    public RateLimitExceededException() {
        super("Too many requests.");
    }

    @Override
    public String code() {
        return "RATE_LIMITED";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.TOO_MANY_REQUESTS;
    }

    @Override
    public String title() {
        return "Rate limit exceeded";
    }
}
