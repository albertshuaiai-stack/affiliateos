package com.affiliateos.backend.identity.web;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UserRegistrationRequest(

    @NotBlank
    @Email
    @Size(max = 320)
    String email,

    @NotBlank
    @Size(min = 2, max = 120)
    String displayName,

    @NotBlank
    @Size(min = 12, max = 72)
    String password,

    @Size(max = 120)
    String workspaceName

) {}
