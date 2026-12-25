package com.affiliateos.backend.identity.web;

public record RegistrationAcceptedResponse(
        String message
) {
    public static RegistrationAcceptedResponse generic() {
        return new RegistrationAcceptedResponse(
                "If the request can be processed, further instructions will be provided."
        );
    }
}
