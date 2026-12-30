package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class IntegrationAuthenticationException extends RuntimeException implements ErrorCodeCarrier {

    public IntegrationAuthenticationException() {
        super("The integration token is invalid or revoked.");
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
        return "Unauthenticated";
    }
}
