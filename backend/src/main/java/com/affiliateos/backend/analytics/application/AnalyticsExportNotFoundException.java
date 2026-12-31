package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class AnalyticsExportNotFoundException extends RuntimeException implements ErrorCodeCarrier {

    public AnalyticsExportNotFoundException() {
        super("Analytics export job was not found.");
    }

    @Override
    public String code() {
        return "ANALYTICS_EXPORT_NOT_FOUND";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.NOT_FOUND;
    }

    @Override
    public String title() {
        return "Analytics export not found";
    }
}
