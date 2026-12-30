package com.affiliateos.backend.workspace.api;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Public workspace contract for new modules (R4-03 / M1).
 *
 * Read methods never lock. {@link #lockForUpdate(UUID)} must be called inside
 * a read-write transaction as the first step of the global lock order
 * (Workspace -> Actor Membership -> target rows). It does not check membership
 * or permissions; callers must still invoke the authorization service.
 */
public interface WorkspaceLookup {

    Optional<WorkspaceSnapshot> findById(UUID workspaceId);

    Optional<WorkspaceSnapshot> lockForUpdate(UUID workspaceId);

    boolean isActive(UUID workspaceId);

    record WorkspaceSnapshot(
            UUID id,
            String slug,
            String name,
            WorkspaceStatus status,
            Instant createdAt
    ) {
    }

    enum WorkspaceStatus {
        ACTIVE,
        SUSPENDED,
        ARCHIVED
    }
}
