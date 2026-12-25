package com.affiliateos.backend.identity.application;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Sanitized outcome of an email delivery attempt.
 *
 * Failure codes are controlled identifiers, never raw provider exception
 * messages or other untrusted text.
 */
public record EmailDeliveryResult(
        Status status,
        String failureCode
) {

    private static final Pattern FAILURE_CODE_PATTERN =
            Pattern.compile("[A-Z][A-Z0-9_]{0,99}");

    public EmailDeliveryResult {
        Objects.requireNonNull(status, "status must not be null");

        if (status == Status.SUCCESS) {
            if (failureCode != null) {
                throw new IllegalArgumentException(
                        "Successful delivery must not have a failure code"
                );
            }
        } else {
            if (failureCode == null
                    || !FAILURE_CODE_PATTERN.matcher(failureCode).matches()) {
                throw new IllegalArgumentException(
                        "Failed delivery requires a valid failure code"
                );
            }
        }
    }

    public static EmailDeliveryResult success() {
        return new EmailDeliveryResult(Status.SUCCESS, null);
    }

    public static EmailDeliveryResult transientFailure(String failureCode) {
        return new EmailDeliveryResult(Status.TRANSIENT_FAILURE, failureCode);
    }

    public static EmailDeliveryResult permanentFailure(String failureCode) {
        return new EmailDeliveryResult(Status.PERMANENT_FAILURE, failureCode);
    }

    public enum Status {
        SUCCESS,
        TRANSIENT_FAILURE,
        PERMANENT_FAILURE
    }
}
