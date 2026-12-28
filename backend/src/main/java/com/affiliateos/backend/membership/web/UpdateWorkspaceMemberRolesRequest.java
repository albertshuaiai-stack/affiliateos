package com.affiliateos.backend.membership.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record UpdateWorkspaceMemberRolesRequest(

        @NotEmpty
        List<@NotBlank String> roleCodes

) {
}
