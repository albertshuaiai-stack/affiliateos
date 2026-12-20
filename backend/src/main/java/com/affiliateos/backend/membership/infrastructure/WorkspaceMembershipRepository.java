package com.affiliateos.backend.membership.infrastructure;

import com.affiliateos.backend.membership.domain.WorkspaceMembership;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WorkspaceMembershipRepository
        extends JpaRepository<WorkspaceMembership, UUID> {

    Optional<WorkspaceMembership> findByWorkspace_IdAndUser_Id(
            UUID workspaceId,
            UUID userId
    );

    boolean existsByWorkspace_IdAndUser_Id(
            UUID workspaceId,
            UUID userId
    );

    List<WorkspaceMembership> findAllByUser_Id(UUID userId);
}
