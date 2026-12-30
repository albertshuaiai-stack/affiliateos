package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class CampaignMappingConflictException extends RuntimeException implements ErrorCodeCarrier {

    public CampaignMappingConflictException() {
        super("The external entity is already mapped to another campaign.");
    }

    @Override
    public String code() {
        return "CAMPAIGN_MAPPING_CONFLICT";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String title() {
        return "Campaign mapping conflict";
    }
}
