package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class CampaignDataConflictException extends RuntimeException implements ErrorCodeCarrier {

    public CampaignDataConflictException() {
        super("The resource conflicts with an existing record.");
    }

    @Override
    public String code() {
        return "DATA_CONFLICT";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String title() {
        return "Data conflict";
    }
}
