package com.affiliateos.backend.membership.web;

import org.springframework.data.domain.Page;

import java.util.List;

public record WorkspaceMemberPageResponse(
        List<WorkspaceMembershipResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {

    public static WorkspaceMemberPageResponse from(
            Page<WorkspaceMembershipResponse> result
    ) {
        return new WorkspaceMemberPageResponse(
                result.getContent(),
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages()
        );
    }
}
