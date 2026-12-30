package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class ScheduledJobNotFoundException extends RuntimeException implements ErrorCodeCarrier {

    public ScheduledJobNotFoundException() {
        super("The scheduled job was not found.");
    }

    @Override
    public String code() {
        return "SCHEDULED_JOB_NOT_FOUND";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.NOT_FOUND;
    }

    @Override
    public String title() {
        return "Scheduled job not found";
    }
}
