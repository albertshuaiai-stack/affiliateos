package com.affiliateos.backend.identity.application;

public class EmailVerificationResendRateLimitUnavailableException
        extends RuntimeException {

    public EmailVerificationResendRateLimitUnavailableException(
            Throwable cause
    ) {
        super("Email verification resend rate limiting is unavailable.", cause);
    }
}
