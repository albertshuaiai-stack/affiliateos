package com.affiliateos.backend.membership.application;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.membership.infrastructure.WorkspaceMembershipRepository;
import com.affiliateos.backend.membership.web.WorkspaceMembershipResponse;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class WorkspaceMembershipQueryService {

    private static final String MEMBERS_READ = "members:read";

    private final WorkspaceMembershipRepository membershipRepository;
    private final WorkspaceAuthorizationService authorizationService;

    public WorkspaceMembershipQueryService(
            WorkspaceMembershipRepository membershipRepository,
            WorkspaceAuthorizationService authorizationService
    ) {
        this.membershipRepository = membershipRepository;
        this.authorizationService = authorizationService;
    }

    @Transactional(readOnly = true)
    public Page<WorkspaceMembershipResponse> listMembers(
            UUID requesterId,
            UUID workspaceId,
            Pageable pageable
    ) {
        authorizationService.requirePermission(
                requesterId,
                workspaceId,
                MEMBERS_READ
        );

        return membershipRepository.findAllByWorkspace_Id(workspaceId, pageable)
                .map(WorkspaceMembershipResponse::from);
    }

    @Transactional(readOnly = true)
    public WorkspaceMembershipResponse getMember(
            UUID requesterId,
            UUID workspaceId,
            UUID targetUserId
    ) {
        authorizationService.requirePermission(
                requesterId,
                workspaceId,
                MEMBERS_READ
        );

        return membershipRepository
                .findByWorkspace_IdAndUser_Id(workspaceId, targetUserId)
                .map(WorkspaceMembershipResponse::from)
                .orElseThrow(WorkspaceAccessDeniedException::new);
    }
}
