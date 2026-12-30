package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class TrackingLinkNotFoundException extends RuntimeException implements ErrorCodeCarrier {

    public TrackingLinkNotFoundException() {
        super("The tracking link was not found.");
    }

    @Override
    public String code() {
        return "TRACKING_LINK_NOT_FOUND";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.NOT_FOUND;
    }

    @Override
    public String title() {
        return "Tracking link not found";
    }
}
