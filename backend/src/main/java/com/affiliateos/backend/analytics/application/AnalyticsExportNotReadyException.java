package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class AnalyticsExportNotReadyException extends RuntimeException implements ErrorCodeCarrier {

    public AnalyticsExportNotReadyException() {
        super("Analytics export is not ready yet.");
    }

    @Override
    public String code() {
        return "ANALYTICS_EXPORT_NOT_READY";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String title() {
        return "Analytics export not ready";
    }
}
