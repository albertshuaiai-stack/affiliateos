package com.affiliateos.backend.membership.web;

import com.affiliateos.backend.authorization.domain.Role;

public record MembershipRoleResponse(
        String code,
        String name
) {

    public static MembershipRoleResponse from(Role role) {
        return new MembershipRoleResponse(
                role.getCode(),
                role.getName()
        );
    }
}
