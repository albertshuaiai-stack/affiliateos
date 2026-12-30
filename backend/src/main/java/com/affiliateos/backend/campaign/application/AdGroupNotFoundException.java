package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class AdGroupNotFoundException extends RuntimeException implements ErrorCodeCarrier {

    public AdGroupNotFoundException() {
        super("The ad group was not found.");
    }

    @Override
    public String code() {
        return "AD_GROUP_NOT_FOUND";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.NOT_FOUND;
    }

    @Override
    public String title() {
        return "Ad group not found";
    }
}
