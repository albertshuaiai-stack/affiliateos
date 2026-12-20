package com.affiliateos.backend.identity.application;

public class PasswordTooLongException extends RuntimeException {

    public PasswordTooLongException() {
        super("Password exceeds the maximum supported length.");
    }
}
