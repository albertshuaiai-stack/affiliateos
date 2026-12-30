package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class AnalyticsRefreshInProgressException extends RuntimeException implements ErrorCodeCarrier {

    public AnalyticsRefreshInProgressException() {
        super("An analytics refresh is already queued or running for this workspace.");
    }

    @Override
    public String code() {
        return "ANALYTICS_REFRESH_IN_PROGRESS";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String title() {
        return "Analytics refresh already in progress";
    }
}
