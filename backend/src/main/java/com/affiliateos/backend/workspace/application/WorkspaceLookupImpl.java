package com.affiliateos.backend.workspace.application;

import com.affiliateos.backend.workspace.api.WorkspaceLookup;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
public class WorkspaceLookupImpl implements WorkspaceLookup {

    private final WorkspaceRepository workspaceRepository;

    public WorkspaceLookupImpl(WorkspaceRepository workspaceRepository) {
        this.workspaceRepository = workspaceRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<WorkspaceSnapshot> findById(UUID workspaceId) {
        return workspaceRepository.findById(Objects.requireNonNull(workspaceId, "workspaceId cannot be null"))
                .map(WorkspaceLookupImpl::snapshot);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<WorkspaceSnapshot> lockForUpdate(UUID workspaceId) {
        Objects.requireNonNull(workspaceId, "workspaceId cannot be null");
        if (TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("lockForUpdate requires a read-write transaction");
        }
        return workspaceRepository.findByIdForUpdate(workspaceId)
                .map(WorkspaceLookupImpl::snapshot);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isActive(UUID workspaceId) {
        return workspaceRepository.findById(Objects.requireNonNull(workspaceId, "workspaceId cannot be null"))
                .map(workspace -> workspace.getStatus() == com.affiliateos.backend.workspace.domain.WorkspaceStatus.ACTIVE)
                .orElse(false);
    }

    private static WorkspaceSnapshot snapshot(Workspace workspace) {
        return new WorkspaceSnapshot(
                workspace.getId(),
                workspace.getSlug(),
                workspace.getName(),
                WorkspaceStatus.valueOf(workspace.getStatus().name()),
                workspace.getCreatedAt()
        );
    }
}
