package com.affiliateos.backend.workspace.web;

import com.affiliateos.backend.authorization.application.WorkspaceAccessSnapshot;

import java.util.List;
import java.util.UUID;

/**
 * Response body of {@code GET /api/v1/workspaces/{ws}/me}: the caller's
 * effective permission context in that workspace. Role and permission codes
 * are data for UI visibility; the backend stays the final authorization
 * authority.
 */
public record WorkspaceMeResponse(
        UUID workspaceId,
        String membershipStatus,
        List<String> roleCodes,
        List<String> permissions
) {

    public static WorkspaceMeResponse from(WorkspaceAccessSnapshot snapshot) {
        return new WorkspaceMeResponse(
                snapshot.workspaceId(),
                snapshot.membershipStatus(),
                snapshot.roleCodes(),
                snapshot.permissionCodes()
        );
    }
}
