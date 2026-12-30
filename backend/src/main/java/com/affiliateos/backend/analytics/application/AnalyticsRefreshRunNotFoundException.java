package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class AnalyticsRefreshRunNotFoundException extends RuntimeException implements ErrorCodeCarrier {

    public AnalyticsRefreshRunNotFoundException() {
        super("Analytics refresh run was not found.");
    }

    @Override
    public String code() {
        return "ANALYTICS_REFRESH_NOT_FOUND";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.NOT_FOUND;
    }

    @Override
    public String title() {
        return "Analytics refresh run not found";
    }
}
