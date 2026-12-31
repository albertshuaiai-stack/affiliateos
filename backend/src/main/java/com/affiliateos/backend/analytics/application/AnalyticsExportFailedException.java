package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class AnalyticsExportFailedException extends RuntimeException implements ErrorCodeCarrier {

    public AnalyticsExportFailedException() {
        super("Analytics export failed.");
    }

    @Override
    public String code() {
        return "ANALYTICS_EXPORT_FAILED";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String title() {
        return "Analytics export failed";
    }
}
