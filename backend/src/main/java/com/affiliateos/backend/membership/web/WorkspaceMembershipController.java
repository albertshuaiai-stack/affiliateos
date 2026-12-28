package com.affiliateos.backend.membership.web;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.membership.application.WorkspaceMembershipQueryService;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/workspaces/{workspaceId}/members")
public class WorkspaceMembershipController {

    private static final int DEFAULT_PAGE = 0;
    private static final int DEFAULT_SIZE = 20;
    private static final int MAX_SIZE = 100;

    private static final Sort MEMBER_SORT = Sort.by(
            Sort.Order.desc("createdAt"),
            Sort.Order.asc("id")
    );

    private final WorkspaceMembershipQueryService queryService;

    public WorkspaceMembershipController(
            WorkspaceMembershipQueryService queryService
    ) {
        this.queryService = queryService;
    }

    @GetMapping
    public ResponseEntity<WorkspaceMemberPageResponse> listMembers(
            @PathVariable UUID workspaceId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID requesterId = resolveUserId(jwt);

        if (page < 0 || size < 1 || size > MAX_SIZE) {
            throw new InvalidMemberPaginationException();
        }

        Pageable pageable = PageRequest.of(page, size, MEMBER_SORT);

        WorkspaceMemberPageResponse response =
                WorkspaceMemberPageResponse.from(
                        queryService.listMembers(
                                requesterId,
                                workspaceId,
                                pageable
                        )
                );

        return ResponseEntity.ok(response);
    }

    @GetMapping("/{userId}")
    public ResponseEntity<WorkspaceMembershipResponse> getMember(
            @PathVariable UUID workspaceId,
            @PathVariable UUID userId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID requesterId = resolveUserId(jwt);

        WorkspaceMembershipResponse response = queryService.getMember(
                requesterId,
                workspaceId,
                userId
        );

        return ResponseEntity.ok(response);
    }

    private UUID resolveUserId(Jwt jwt) {
        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new WorkspaceAccessDeniedException();
        }
    }
}
