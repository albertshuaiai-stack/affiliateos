package com.affiliateos.backend.notification.web;

import com.affiliateos.backend.notification.application.PreferenceView;

public record PreferenceResponse(
        String category,
        boolean emailEnabled,
        boolean inAppEnabled,
        String source,
        boolean critical
) {

    public static PreferenceResponse from(PreferenceView view) {
        return new PreferenceResponse(
                view.category(),
                view.emailEnabled(),
                view.inAppEnabled(),
                view.source(),
                view.critical()
        );
    }
}
