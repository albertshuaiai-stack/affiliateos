package com.affiliateos.backend.affiliate.application;

import com.affiliateos.backend.affiliate.domain.Program;

import java.time.Instant;
import java.util.UUID;

public record ProgramView(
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
    public static ProgramView from(Program program, String networkCode) {
        return new ProgramView(
                program.getId(),
                program.getWorkspaceId(),
                program.getNetworkAccountId(),
                networkCode,
                program.getExternalProgramId(),
                program.getName(),
                program.getAdvertiserName(),
                program.getProgramUrl(),
                program.getStatus().name(),
                program.getSource().name(),
                program.getLastSyncedAt(),
                program.getCreatedAt(),
                program.getUpdatedAt()
        );
    }
}
