package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class WebhookTokenNotFoundException extends RuntimeException implements ErrorCodeCarrier {

    public WebhookTokenNotFoundException() {
        super("No webhook token exists for this network account.");
    }

    @Override
    public String code() {
        return "WEBHOOK_TOKEN_NOT_FOUND";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.NOT_FOUND;
    }

    @Override
    public String title() {
        return "Webhook token not found";
    }
}
