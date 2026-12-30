package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class AnalyticsExportExpiredException extends RuntimeException implements ErrorCodeCarrier {

    public AnalyticsExportExpiredException() {
        super("Analytics export has expired.");
    }

    @Override
    public String code() {
        return "ANALYTICS_EXPORT_EXPIRED";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String title() {
        return "Analytics export expired";
    }
}
