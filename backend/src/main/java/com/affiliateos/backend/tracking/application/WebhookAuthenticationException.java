package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

/** Generic 401 for bad token / bad signature / replay; never reveals the reason. */
public class WebhookAuthenticationException extends RuntimeException implements ErrorCodeCarrier {

    public WebhookAuthenticationException() {
        super("Webhook authentication failed.");
    }

    @Override
    public String code() {
        return "UNAUTHENTICATED";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.UNAUTHORIZED;
    }

    @Override
    public String title() {
        return "Authentication failed";
    }
}
