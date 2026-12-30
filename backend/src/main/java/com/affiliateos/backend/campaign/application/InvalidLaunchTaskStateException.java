package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class InvalidLaunchTaskStateException extends RuntimeException implements ErrorCodeCarrier {

    public InvalidLaunchTaskStateException() {
        super("The launch task cannot be changed in its current state.");
    }

    @Override
    public String code() {
        return "INVALID_LAUNCH_TASK_STATE";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String title() {
        return "Invalid launch task state";
    }
}
