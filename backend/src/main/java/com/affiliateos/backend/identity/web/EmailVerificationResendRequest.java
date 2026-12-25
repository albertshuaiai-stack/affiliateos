package com.affiliateos.backend.identity.web;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record EmailVerificationResendRequest(

        @NotBlank
        @Email
        @Size(max = 320)
        String email

) {
}
