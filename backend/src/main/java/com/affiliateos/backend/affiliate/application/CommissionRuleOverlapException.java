package com.affiliateos.backend.affiliate.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class CommissionRuleOverlapException extends RuntimeException implements ErrorCodeCarrier {

    public CommissionRuleOverlapException() {
        super("The commission rule overlaps with an existing active rule for this offer.");
    }

    @Override
    public String code() {
        return "COMMISSION_RULE_OVERLAP";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String title() {
        return "Commission rule overlap";
    }
}
