package com.affiliateos.backend.workspace.api;

import java.time.Instant;
import java.util.List;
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

    /**
     * Ids of all ACTIVE workspaces (4.10.7: system-level schedulers such as
     * the analytics background refresh iterate active workspaces; read-only,
     * no lock). Background work must still be per-workspace serialised by the
     * owning module (e.g. the metric_refresh_runs partial unique index).
     */
    List<UUID> listActiveWorkspaceIds();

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
