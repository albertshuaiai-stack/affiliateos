package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class InvalidCredentialPayloadException
        extends RuntimeException
        implements ErrorCodeCarrier {

    public InvalidCredentialPayloadException() {
        super("The credential payload does not match the provider schema.");
    }

    public InvalidCredentialPayloadException(String message) {
        super(message == null || message.isBlank()
                ? "The credential payload does not match the provider schema."
                : message);
    }

    @Override
    public String code() {
        return "INVALID_CREDENTIAL_PAYLOAD";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.BAD_REQUEST;
    }

    @Override
    public String title() {
        return "Invalid credential payload";
    }
}
