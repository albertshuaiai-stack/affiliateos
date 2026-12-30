package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class InvalidTrackingLinkStateException extends RuntimeException implements ErrorCodeCarrier {

    public InvalidTrackingLinkStateException() {
        super("The tracking link cannot be changed in its current state.");
    }

    @Override
    public String code() {
        return "INVALID_TRACKING_LINK_STATE";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String title() {
        return "Invalid tracking link state";
    }
}
