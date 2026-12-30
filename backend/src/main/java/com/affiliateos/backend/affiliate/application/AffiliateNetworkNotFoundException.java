package com.affiliateos.backend.affiliate.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class AffiliateNetworkNotFoundException extends RuntimeException implements ErrorCodeCarrier {

    public AffiliateNetworkNotFoundException() {
        super("The affiliate network was not found.");
    }

    @Override
    public String code() {
        return "AFFILIATE_NETWORK_NOT_FOUND";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.NOT_FOUND;
    }

    @Override
    public String title() {
        return "Affiliate network not found";
    }
}
