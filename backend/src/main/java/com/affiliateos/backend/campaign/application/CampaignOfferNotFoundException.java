package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class CampaignOfferNotFoundException extends RuntimeException implements ErrorCodeCarrier {

    public CampaignOfferNotFoundException() {
        super("The offer was not found.");
    }

    @Override
    public String code() {
        return "OFFER_NOT_FOUND";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.NOT_FOUND;
    }

    @Override
    public String title() {
        return "Offer not found";
    }
}
