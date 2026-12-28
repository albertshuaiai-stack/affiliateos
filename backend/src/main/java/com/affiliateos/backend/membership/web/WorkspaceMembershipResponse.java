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
        List<MembershipRoleResponse> roleResponses =
                membership.getRoles().stream()
                        .sorted(Comparator.comparing(role -> role.getCode()))
                        .map(MembershipRoleResponse::from)
                        .toList();

        return new WorkspaceMembershipResponse(
                membership.getId(),
                membership.getUser().getId(),
                membership.getUser().getEmail(),
                membership.getUser().getDisplayName(),
                membership.getStatus().name(),
                membership.getJoinedAt(),
                membership.getCreatedAt(),
                roleResponses
        );
    }
}
