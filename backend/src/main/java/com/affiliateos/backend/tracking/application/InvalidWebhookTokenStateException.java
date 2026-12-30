package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class InvalidWebhookTokenStateException extends RuntimeException implements ErrorCodeCarrier {

    public InvalidWebhookTokenStateException() {
        super("The webhook token cannot be rotated in its current state.");
    }

    @Override
    public String code() {
        return "INVALID_WEBHOOK_TOKEN_STATE";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String title() {
        return "Invalid webhook token state";
    }
}
