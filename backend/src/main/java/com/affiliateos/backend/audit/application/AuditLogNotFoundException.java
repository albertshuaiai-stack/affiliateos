package com.affiliateos.backend.audit.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class AuditLogNotFoundException
        extends RuntimeException
        implements ErrorCodeCarrier {

    public AuditLogNotFoundException() {
        super("The audit log entry was not found.");
    }

    @Override
    public String code() {
        return "AUDIT_LOG_NOT_FOUND";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.NOT_FOUND;
    }

    @Override
    public String title() {
        return "Audit log not found";
    }
}
