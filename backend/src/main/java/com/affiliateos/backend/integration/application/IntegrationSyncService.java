package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.audit.application.AuditLogService;
import com.affiliateos.backend.authorization.application.WorkspaceAccessDeniedException;
import com.affiliateos.backend.authorization.application.WorkspaceAuthorizationService;
import com.affiliateos.backend.integration.domain.ConnectionStatus;
import com.affiliateos.backend.integration.domain.IntegrationConnection;
import com.affiliateos.backend.integration.domain.IntegrationProvider;
import com.affiliateos.backend.integration.domain.IntegrationSyncRun;
import com.affiliateos.backend.integration.domain.SyncRunSourceModule;
import com.affiliateos.backend.integration.domain.SyncRunStatus;
import com.affiliateos.backend.integration.domain.SyncRunTrigger;
import com.affiliateos.backend.integration.infrastructure.IntegrationConnectionRepository;
import com.affiliateos.backend.integration.infrastructure.IntegrationProviderRepository;
import com.affiliateos.backend.integration.infrastructure.IntegrationSyncRunRepository;
import com.affiliateos.backend.workspace.api.WorkspaceLookup;

import jakarta.persistence.criteria.Predicate;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Manual sync trigger and read model for sync runs (4.11 design §4.1).
 * Automatic scheduling (4.9 task / workflow) is a later phase; a manual
 * trigger creates a QUEUED run, appends the {@code integration.sync.requested}
 * outbox event and returns 202 immediately. The {@link SyncRunExecutor} runs
 * when the outbox event is consumed.
 */
@Service
public class IntegrationSyncService {

    private static final String RESOURCE_TYPE = "INTEGRATION_CONNECTION";
    private static final String ACTION_REQUESTED = "INTEGRATION_SYNC_REQUESTED";
    private static final List<SyncRunStatus> ACTIVE_STATUSES =
            List.of(SyncRunStatus.QUEUED, SyncRunStatus.RUNNING);

    private final WorkspaceLookup workspaceLookup;
    private final WorkspaceAuthorizationService authorizationService;
    private final AuditLogService auditLogService;
    private final IntegrationConnectionRepository connectionRepository;
    private final IntegrationProviderRepository providerRepository;
    private final IntegrationSyncRunRepository syncRunRepository;
    private final IntegrationAdapterRegistry adapterRegistry;
    private final IntegrationContextFactory contextFactory;
    private final IntegrationOutboxPublisher outboxPublisher;

    public IntegrationSyncService(
            WorkspaceLookup workspaceLookup,
            WorkspaceAuthorizationService authorizationService,
            AuditLogService auditLogService,
            IntegrationConnectionRepository connectionRepository,
            IntegrationProviderRepository providerRepository,
            IntegrationSyncRunRepository syncRunRepository,
            IntegrationAdapterRegistry adapterRegistry,
            IntegrationContextFactory contextFactory,
            IntegrationOutboxPublisher outboxPublisher
    ) {
        this.workspaceLookup = workspaceLookup;
        this.authorizationService = authorizationService;
        this.auditLogService = auditLogService;
        this.connectionRepository = connectionRepository;
        this.providerRepository = providerRepository;
        this.syncRunRepository = syncRunRepository;
        this.adapterRegistry = adapterRegistry;
        this.contextFactory = contextFactory;
        this.outboxPublisher = outboxPublisher;
    }

    @Transactional
    public IntegrationSyncRun triggerManualSync(
            UUID actorUserId,
            UUID workspaceId,
            UUID connectionId,
            Instant windowStart,
            Instant windowEnd
    ) {
        lockWorkspace(workspaceId);
        authorizationService.requirePermissionForUpdate(
                actorUserId,
                workspaceId,
                IntegrationPermissions.MANAGE
        );

        IntegrationConnection connection = connectionRepository
                .findByIdAndWorkspaceIdForUpdate(connectionId, workspaceId)
                .orElseThrow(IntegrationConnectionNotFoundException::new);
        IntegrationProvider provider = providerRepository
                .findById(connection.getProviderId())
                .orElseThrow(IntegrationProviderNotFoundException::new);
        IntegrationAdapter adapter = adapterRegistry
                .find(provider.getCode())
                .orElseThrow(IntegrationAdapterNotAvailableException::new);

        if (connection.getStatus() == ConnectionStatus.DISABLED) {
            throw new InvalidIntegrationStateException();
        }
        if ((windowStart == null) != (windowEnd == null)) {
            throw new InvalidIntegrationRequestException(
                    "windowStart and windowEnd must be provided together."
            );
        }
        if (windowStart != null && !windowStart.isBefore(windowEnd)) {
            throw new InvalidIntegrationRequestException(
                    "windowStart must be before windowEnd."
            );
        }

        contextFactory.requireRequiredCredentials(
                workspaceId,
                connection,
                adapter
        );

        if (syncRunRepository.existsByWorkspaceIdAndConnectionIdAndStatusIn(
                workspaceId,
                connectionId,
                ACTIVE_STATUSES
        )) {
            throw new SyncAlreadyRunningException();
        }

        IntegrationSyncRun run;
        try {
            run = syncRunRepository.saveAndFlush(IntegrationSyncRun.queued(
                    workspaceId,
                    provider.getId(),
                    connectionId,
                    SyncRunTrigger.MANUAL,
                    windowStart,
                    windowEnd,
                    actorUserId
            ));
        } catch (DataIntegrityViolationException exception) {
            throw new SyncAlreadyRunningException();
        }

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("syncRunId", run.getId().toString());
        metadata.put("providerCode", provider.getCode());
        auditLogService.recordSuccess(
                actorUserId,
                workspaceId,
                ACTION_REQUESTED,
                RESOURCE_TYPE,
                connectionId.toString(),
                metadata
        );

        outboxPublisher.publishSyncRequested(run);
        return run;
    }

    @Transactional(readOnly = true)
    public Page<IntegrationSyncRun> listConnectionSyncRuns(
            UUID userId,
            UUID workspaceId,
            UUID connectionId,
            int page,
            int size,
            SyncRunStatus status
    ) {
        IntegrationConnectionQueryService.validatePaging(page, size);
        authorizationService.requirePermission(
                userId,
                workspaceId,
                IntegrationPermissions.READ
        );
        connectionRepository.findByIdAndWorkspaceId(connectionId, workspaceId)
                .orElseThrow(IntegrationConnectionNotFoundException::new);
        return syncRunRepository.findAll(
                runSpecification(
                        workspaceId,
                        connectionId,
                        null,
                        status,
                        null,
                        null,
                        null
                ),
                runPageable(page, size)
        );
    }

    @Transactional(readOnly = true)
    public Page<IntegrationSyncRun> listWorkspaceSyncRuns(
            UUID userId,
            UUID workspaceId,
            int page,
            int size,
            String providerCode,
            SyncRunStatus status,
            SyncRunSourceModule sourceModule,
            Instant from,
            Instant to
    ) {
        IntegrationConnectionQueryService.validatePaging(page, size);
        authorizationService.requirePermission(
                userId,
                workspaceId,
                IntegrationPermissions.READ
        );
        Pageable pageable = runPageable(page, size);
        UUID providerId = null;
        if (providerCode != null && !providerCode.isBlank()) {
            providerId = providerRepository.findByCode(providerCode.trim())
                    .map(IntegrationProvider::getId)
                    .orElse(null);
            if (providerId == null) {
                return Page.empty(pageable);
            }
        }
        return syncRunRepository.findAll(
                runSpecification(
                        workspaceId,
                        null,
                        providerId,
                        status,
                        sourceModule,
                        from,
                        to
                ),
                pageable
        );
    }

    private static Pageable runPageable(int page, int size) {
        return PageRequest.of(
                page,
                size,
                Sort.by(
                        Sort.Order.desc("createdAt"),
                        Sort.Order.asc("id")
                )
        );
    }

    private static Specification<IntegrationSyncRun> runSpecification(
            UUID workspaceId,
            UUID connectionId,
            UUID providerId,
            SyncRunStatus status,
            SyncRunSourceModule sourceModule,
            Instant from,
            Instant to
    ) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("workspaceId"), workspaceId));
            if (connectionId != null) {
                predicates.add(cb.equal(root.get("connectionId"), connectionId));
            }
            if (providerId != null) {
                predicates.add(cb.equal(root.get("providerId"), providerId));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (sourceModule != null) {
                predicates.add(cb.equal(root.get("sourceModule"), sourceModule));
            }
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), from));
            }
            if (to != null) {
                predicates.add(cb.lessThan(root.get("createdAt"), to));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    @Transactional(readOnly = true)
    public IntegrationSyncRun getSyncRun(
            UUID userId,
            UUID workspaceId,
            UUID syncRunId
    ) {
        authorizationService.requirePermission(
                userId,
                workspaceId,
                IntegrationPermissions.READ
        );
        return syncRunRepository.findByIdAndWorkspaceId(syncRunId, workspaceId)
                .orElseThrow(SyncRunNotFoundException::new);
    }

    private void lockWorkspace(UUID workspaceId) {
        workspaceLookup.lockForUpdate(workspaceId)
                .orElseThrow(WorkspaceAccessDeniedException::new);
    }
}
