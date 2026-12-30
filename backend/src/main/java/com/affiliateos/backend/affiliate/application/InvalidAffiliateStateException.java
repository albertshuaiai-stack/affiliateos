package com.affiliateos.backend.affiliate.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class InvalidAffiliateStateException extends RuntimeException implements ErrorCodeCarrier {

    public InvalidAffiliateStateException() {
        super("The affiliate resource cannot be changed in its current state.");
    }

    @Override
    public String code() {
        return "INVALID_AFFILIATE_STATE";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String title() {
        return "Invalid affiliate state";
    }
}
