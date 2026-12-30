package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class LaunchPayloadIncompleteException extends RuntimeException implements ErrorCodeCarrier {

    public LaunchPayloadIncompleteException() {
        super("The launch payload is incomplete.");
    }

    @Override
    public String code() {
        return "LAUNCH_PAYLOAD_INCOMPLETE";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String title() {
        return "Launch payload incomplete";
    }
}
