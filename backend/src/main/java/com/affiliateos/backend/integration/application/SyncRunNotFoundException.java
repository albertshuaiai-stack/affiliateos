package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class SyncRunNotFoundException
        extends RuntimeException
        implements ErrorCodeCarrier {

    public SyncRunNotFoundException() {
        super("The sync run was not found.");
    }

    @Override
    public String code() {
        return "SYNC_RUN_NOT_FOUND";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.NOT_FOUND;
    }

    @Override
    public String title() {
        return "Sync run not found";
    }
}
