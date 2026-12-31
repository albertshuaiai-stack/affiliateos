package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class InvalidAnalyticsAnomalyStateException extends RuntimeException implements ErrorCodeCarrier {

    public InvalidAnalyticsAnomalyStateException() {
        super("The analytics anomaly is not in a state that allows this action.");
    }

    @Override
    public String code() {
        return "INVALID_ANALYTICS_STATE";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String title() {
        return "Invalid analytics anomaly state";
    }
}
