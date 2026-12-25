package com.affiliateos.backend.identity.application;

public class InvalidEmailVerificationTokenException
        extends RuntimeException {

    public InvalidEmailVerificationTokenException() {
        super("The email verification token is invalid or expired.");
    }
}
