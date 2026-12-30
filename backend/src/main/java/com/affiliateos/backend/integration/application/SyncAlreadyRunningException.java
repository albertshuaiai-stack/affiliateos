package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class SyncAlreadyRunningException
        extends RuntimeException
        implements ErrorCodeCarrier {

    public SyncAlreadyRunningException() {
        super("A sync run is already queued or running for this connection.");
    }

    @Override
    public String code() {
        return "SYNC_ALREADY_RUNNING";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String title() {
        return "Sync already running";
    }
}
