package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class PlacementNotFoundException extends RuntimeException implements ErrorCodeCarrier {

    public PlacementNotFoundException() {
        super("The placement was not found.");
    }

    @Override
    public String code() {
        return "PLACEMENT_NOT_FOUND";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.NOT_FOUND;
    }

    @Override
    public String title() {
        return "Placement not found";
    }
}
