package com.affiliateos.backend.membership.web;

import java.time.Instant;

public record WorkspaceMemberInvitationCreatedResponse(
        String token,
        Instant expiresAt
) {
}
