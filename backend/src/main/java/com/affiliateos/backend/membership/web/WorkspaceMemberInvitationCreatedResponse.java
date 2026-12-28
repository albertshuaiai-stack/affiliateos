package com.affiliateos.backend.membership.web;

import java.time.Instant;
import java.util.UUID;

public record WorkspaceMemberInvitationCreatedResponse(
        UUID invitationId,
        String token,
        Instant expiresAt,
        String status
) {

}
