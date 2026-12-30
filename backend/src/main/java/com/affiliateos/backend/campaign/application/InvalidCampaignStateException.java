package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class InvalidCampaignStateException extends RuntimeException implements ErrorCodeCarrier {

    public InvalidCampaignStateException() {
        super("The campaign cannot be changed in its current state.");
    }

    @Override
    public String code() {
        return "INVALID_CAMPAIGN_STATE";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String title() {
        return "Invalid campaign state";
    }
}
