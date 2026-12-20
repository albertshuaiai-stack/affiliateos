package com.affiliateos.backend.identity.web;

import java.util.UUID;

public record UserRegistrationResponse(
    UUID userId,
    UUID workspaceId,
    UUID membershipId,
    String email,
    String workspaceName,
    String workspaceSlug,
    String accountStatus,
    String message
) {}
