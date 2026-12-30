package com.affiliateos.backend.notification.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

public class InvalidNotificationStateException
        extends RuntimeException
        implements ErrorCodeCarrier {

    public InvalidNotificationStateException() {
        super("The notification cannot be changed in its current state.");
    }

    @Override
    public String code() {
        return "INVALID_NOTIFICATION_STATE";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.CONFLICT;
    }

    @Override
    public String title() {
        return "Invalid notification state";
    }
}
