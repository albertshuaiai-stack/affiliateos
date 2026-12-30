package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class TrafficSourceNotFoundException extends RuntimeException implements ErrorCodeCarrier {

    public TrafficSourceNotFoundException() {
        super("The traffic source was not found.");
    }

    @Override
    public String code() {
        return "TRAFFIC_SOURCE_NOT_FOUND";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.NOT_FOUND;
    }

    @Override
    public String title() {
        return "Traffic source not found";
    }
}
