package com.affiliateos.backend.campaign.application;

import com.affiliateos.backend.campaign.domain.TrafficSource;

import java.util.UUID;

public record TrafficSourceView(
        UUID id,
        String code,
        String name,
        String type,
        String status
) {
    public static TrafficSourceView from(TrafficSource source) {
        return new TrafficSourceView(
                source.getId(),
                source.getCode(),
                source.getName(),
                source.getType().name(),
                source.getStatus().name()
        );
    }
}
