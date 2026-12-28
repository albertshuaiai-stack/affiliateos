package com.affiliateos.backend.workspace.web;

import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.domain.WorkspaceStatus;

import java.util.UUID;

public record WorkspaceResponse(
        UUID id,
        String name,
        String slug,
        WorkspaceStatus status
) {

    public static WorkspaceResponse from(Workspace workspace) {
        return new WorkspaceResponse(
                workspace.getId(),
                workspace.getName(),
                workspace.getSlug(),
                workspace.getStatus()
        );
    }
}
