package com.affiliateos.backend.campaign.web;

import com.affiliateos.backend.campaign.application.TrafficSourceView;

import java.util.UUID;

public record TrafficSourceResponse(
        UUID id,
        String code,
        String name,
        String type,
        String status
) {
    public static TrafficSourceResponse from(TrafficSourceView view) {
        return new TrafficSourceResponse(view.id(), view.code(), view.name(), view.type(), view.status());
    }
}
