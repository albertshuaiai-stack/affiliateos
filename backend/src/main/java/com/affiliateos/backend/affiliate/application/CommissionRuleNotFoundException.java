package com.affiliateos.backend.affiliate.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class CommissionRuleNotFoundException extends RuntimeException implements ErrorCodeCarrier {

    public CommissionRuleNotFoundException() {
        super("The commission rule was not found.");
    }

    @Override
    public String code() {
        return "COMMISSION_RULE_NOT_FOUND";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.NOT_FOUND;
    }

    @Override
    public String title() {
        return "Commission rule not found";
    }
}
