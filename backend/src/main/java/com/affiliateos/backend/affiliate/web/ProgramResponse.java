package com.affiliateos.backend.affiliate.web;

import com.affiliateos.backend.affiliate.application.ProgramView;

import java.time.Instant;
import java.util.UUID;

public record ProgramResponse(
        UUID id,
        UUID workspaceId,
        UUID networkAccountId,
        String networkCode,
        String externalProgramId,
        String name,
        String advertiserName,
        String programUrl,
        String status,
        String source,
        Instant lastSyncedAt,
        Instant createdAt,
        Instant updatedAt
) {
    public static ProgramResponse from(ProgramView view) {
        return new ProgramResponse(
                view.id(),
                view.workspaceId(),
                view.networkAccountId(),
                view.networkCode(),
                view.externalProgramId(),
                view.name(),
                view.advertiserName(),
                view.programUrl(),
                view.status(),
                view.source(),
                view.lastSyncedAt(),
                view.createdAt(),
                view.updatedAt()
        );
    }
}
