package com.affiliateos.backend.membership.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AcceptWorkspaceMemberInvitationRequest(

        @NotBlank
        @Size(max = 128)
        String token

) {
}
