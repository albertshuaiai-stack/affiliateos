package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class AnalyticsExportQuotaExceededException extends RuntimeException implements ErrorCodeCarrier {

    public AnalyticsExportQuotaExceededException() {
        super("Analytics export quota or concurrency limit exceeded.");
    }

    @Override
    public String code() {
        return "ANALYTICS_EXPORT_QUOTA_EXCEEDED";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.TOO_MANY_REQUESTS;
    }

    @Override
    public String title() {
        return "Analytics export quota exceeded";
    }
}
