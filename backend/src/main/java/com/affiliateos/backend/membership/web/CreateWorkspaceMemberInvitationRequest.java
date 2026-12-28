package com.affiliateos.backend.membership.web;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateWorkspaceMemberInvitationRequest(

        @NotBlank
        @Email
        @Size(max = 320)
        String email

) {
}
