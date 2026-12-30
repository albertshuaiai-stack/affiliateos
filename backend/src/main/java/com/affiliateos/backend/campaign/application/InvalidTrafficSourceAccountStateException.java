package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class InvalidTrafficSourceAccountStateException extends RuntimeException implements ErrorCodeCarrier {

    public InvalidTrafficSourceAccountStateException() {
        super("The traffic source account cannot be changed in its current state.");
    }

    @Override
    public String code() {
        return "INVALID_TRAFFIC_SOURCE_ACCOUNT_STATE";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String title() {
        return "Invalid traffic source account state";
    }
}
