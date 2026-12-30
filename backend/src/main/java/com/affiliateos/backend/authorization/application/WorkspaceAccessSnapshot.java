package com.affiliateos.backend.authorization.application;

import java.util.List;
import java.util.UUID;

/**
 * Effective authorization context of one user inside one workspace
 * (GET /api/v1/workspaces/{ws}/me, G1 permission context).
 *
 * <p>Only produced for an ACTIVE membership in an ACTIVE workspace held by
 * an ACTIVE user; {@code membershipStatus} is therefore {@code ACTIVE} on
 * every successful response. Role and permission codes are the effective
 * ones granted by the membership's current roles, sorted for stable output.
 * The frontend uses these codes for UI visibility only; the backend remains
 * the final authority for every request.</p>
 */
public record WorkspaceAccessSnapshot(
        UUID workspaceId,
        String membershipStatus,
        List<String> roleCodes,
        List<String> permissionCodes
) {

    public WorkspaceAccessSnapshot {
        roleCodes = List.copyOf(roleCodes);
        permissionCodes = List.copyOf(permissionCodes);
    }
}
