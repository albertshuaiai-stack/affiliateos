package com.affiliateos.backend.membership.web;

import com.affiliateos.backend.membership.domain.WorkspaceMembership;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

public record WorkspaceMembershipResponse(
        UUID membershipId,
        UUID userId,
        String email,
        String displayName,
        String status,
        Instant joinedAt,
        Instant createdAt,
        List<MembershipRoleResponse> roles
) {

    public static WorkspaceMembershipResponse from(
            WorkspaceMembership membership
    ) {
        return from(membership, true);
    }

    public static WorkspaceMembershipResponse from(
            WorkspaceMembership membership,
            boolean emailVisible
    ) {
        List<MembershipRoleResponse> roleResponses =
                membership.getRoles().stream()
                        .sorted(Comparator.comparing(role -> role.getCode()))
                        .map(MembershipRoleResponse::from)
                        .toList();

        String email = membership.getUser().getEmail();
        if (!emailVisible) {
            email = maskEmail(email);
        }

        return new WorkspaceMembershipResponse(
                membership.getId(),
                membership.getUser().getId(),
                email,
                membership.getUser().getDisplayName(),
                membership.getStatus().name(),
                membership.getJoinedAt(),
                membership.getCreatedAt(),
                roleResponses
        );
    }

    private static String maskEmail(String email) {
        if (email == null || email.isBlank()) {
            return email;
        }

        int atIndex = email.indexOf('@');

        if (atIndex <= 0) {
            return "***";
        }

        return email.charAt(0) + "***" + email.substring(atIndex);
    }
}
