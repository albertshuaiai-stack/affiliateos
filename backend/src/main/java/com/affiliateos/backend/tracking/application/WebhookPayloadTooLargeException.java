package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class WebhookPayloadTooLargeException extends RuntimeException implements ErrorCodeCarrier {

    public WebhookPayloadTooLargeException() {
        super("Payload is too large.");
    }

    @Override
    public String code() {
        return "PAYLOAD_TOO_LARGE";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.PAYLOAD_TOO_LARGE;
    }

    @Override
    public String title() {
        return "Payload too large";
    }
}
