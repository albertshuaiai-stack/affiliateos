package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class LaunchTaskNotFoundException extends RuntimeException implements ErrorCodeCarrier {

    public LaunchTaskNotFoundException() {
        super("The launch task was not found.");
    }

    @Override
    public String code() {
        return "LAUNCH_TASK_NOT_FOUND";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.NOT_FOUND;
    }

    @Override
    public String title() {
        return "Launch task not found";
    }
}
