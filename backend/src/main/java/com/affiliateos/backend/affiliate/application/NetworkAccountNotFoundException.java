package com.affiliateos.backend.affiliate.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class NetworkAccountNotFoundException extends RuntimeException implements ErrorCodeCarrier {

    public NetworkAccountNotFoundException() {
        super("The affiliate network account was not found.");
    }

    @Override
    public String code() {
        return "NETWORK_ACCOUNT_NOT_FOUND";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.NOT_FOUND;
    }

    @Override
    public String title() {
        return "Network account not found";
    }
}
