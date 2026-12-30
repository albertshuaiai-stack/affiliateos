package com.affiliateos.backend.notification.application;

import com.affiliateos.backend.platform.exception.ErrorCodeCarrier;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

/**
 * A notification that does not exist, belongs to another recipient or is not
 * visible in the in-app inbox is always reported as this single 404 (no
 * existence leak).
 */
public class NotificationNotFoundException
        extends RuntimeException
        implements ErrorCodeCarrier {

    public NotificationNotFoundException() {
        super("The notification was not found.");
    }

    @Override
    public String code() {
        return "NOTIFICATION_NOT_FOUND";
    }

    @Override
    public HttpStatusCode status() {
        return HttpStatus.NOT_FOUND;
    }

    @Override
    public String title() {
        return "Notification not found";
    }
}
