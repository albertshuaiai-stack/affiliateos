package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class CampaignNotFoundException extends RuntimeException implements ErrorCodeCarrier {

    public CampaignNotFoundException() {
        super("The campaign was not found.");
    }

    @Override
    public String code() {
        return "CAMPAIGN_NOT_FOUND";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.NOT_FOUND;
    }

    @Override
    public String title() {
        return "Campaign not found";
    }
}
