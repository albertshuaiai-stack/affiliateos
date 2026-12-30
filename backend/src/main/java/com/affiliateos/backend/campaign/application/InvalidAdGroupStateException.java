package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class InvalidAdGroupStateException extends RuntimeException implements ErrorCodeCarrier {

    public InvalidAdGroupStateException() {
        super("The ad group cannot be changed in its current state.");
    }

    @Override
    public String code() {
        return "INVALID_AD_GROUP_STATE";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String title() {
        return "Invalid ad group state";
    }
}
