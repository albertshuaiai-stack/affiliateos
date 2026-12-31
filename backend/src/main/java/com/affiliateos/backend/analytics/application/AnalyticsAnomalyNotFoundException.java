package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class AnalyticsAnomalyNotFoundException extends RuntimeException implements ErrorCodeCarrier {

    public AnalyticsAnomalyNotFoundException() {
        super("Analytics anomaly was not found.");
    }

    @Override
    public String code() {
        return "ANALYTICS_ANOMALY_NOT_FOUND";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.NOT_FOUND;
    }

    @Override
    public String title() {
        return "Analytics anomaly not found";
    }
}
