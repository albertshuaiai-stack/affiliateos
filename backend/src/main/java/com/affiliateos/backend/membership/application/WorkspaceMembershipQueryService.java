package com.affiliateos.backend.membership.application;

import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.membership.domain.MembershipStatus;
import com.affiliateos.backend.membership.domain.WorkspaceMembership;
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
    private static final String MEMBERS_MANAGE = "members:manage";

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
            Pageable pageable,
            boolean includeRemoved
    ) {
        authorizationService.requirePermission(
                requesterId,
                workspaceId,
                MEMBERS_READ
        );

        boolean canManage = authorizationService.hasPermission(
                requesterId,
                workspaceId,
                MEMBERS_MANAGE
        );

        if (includeRemoved && !canManage) {
            throw new WorkspaceAccessDeniedException();
        }

        Page<WorkspaceMembership> memberships = includeRemoved
                ? membershipRepository.findAllByWorkspace_Id(workspaceId, pageable)
                : membershipRepository.findAllByWorkspace_IdAndStatusNot(
                        workspaceId,
                        MembershipStatus.REMOVED,
                        pageable
                );

        return memberships.map(membership ->
                toResponse(membership, requesterId, canManage));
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

        boolean canManage = authorizationService.hasPermission(
                requesterId,
                workspaceId,
                MEMBERS_MANAGE
        );

        WorkspaceMembership membership = membershipRepository
                .findByWorkspace_IdAndUser_Id(workspaceId, targetUserId)
                .orElseThrow(WorkspaceAccessDeniedException::new);

        if (membership.getStatus() == MembershipStatus.REMOVED) {
            throw new WorkspaceMemberNotFoundException();
        }

        return toResponse(membership, requesterId, canManage);
    }

    private WorkspaceMembershipResponse toResponse(
            WorkspaceMembership membership,
            UUID requesterId,
            boolean canManage
    ) {
        boolean ownMembership = membership.getUser().getId().equals(requesterId);

        return WorkspaceMembershipResponse.from(
                membership,
                canManage || ownMembership
        );
    }
}
