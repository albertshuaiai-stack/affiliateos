package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.integration.domain.ConnectionStatus;
import com.affiliateos.backend.integration.domain.IntegrationConnection;
import com.affiliateos.backend.integration.domain.IntegrationProvider;
import com.affiliateos.backend.integration.domain.IntegrationSyncRun;
import com.affiliateos.backend.integration.domain.SyncRunStatus;
import com.affiliateos.backend.integration.infrastructure.IntegrationConnectionRepository;
import com.affiliateos.backend.integration.infrastructure.IntegrationProviderRepository;
import com.affiliateos.backend.integration.infrastructure.IntegrationSyncRunRepository;
import com.affiliateos.backend.integration.support.IntegrationHttpException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Executes a queued integration sync run (4.11 design §2.1/§6.2):
 *
 * <ol>
 *   <li>claim in a short transaction: QUEUED -&gt; RUNNING, decrypt the
 *       credential into memory only, then commit;</li>
 *   <li>call the provider adapter outside any transaction;</li>
 *   <li>finalize in a short transaction: write counts/cursor/status, update
 *       the connection summary (authentication/permanent failures set ERROR),
 *       and append {@code integration.sync.completed} / {@code .failed}.</li>
 * </ol>
 *
 * <p>Idempotent: a run that is not QUEUED is never executed again; a run that
 * is not RUNNING is never finalized. Unexpected adapter failures finalize the
 * run as FAILED (INTERNAL_ERROR) so a run never stays RUNNING forever.</p>
 */
@Service
public class SyncRunExecutor {

    private static final Logger log =
            LoggerFactory.getLogger(SyncRunExecutor.class);

    private static final Set<String> CONNECTION_ERROR_CODES = Set.of(
            "AUTH_FAILED",
            "FORBIDDEN",
            "CREDENTIAL_EXPIRED",
            "INVALID_CREDENTIALS",
            "SCOPE_MISSING"
    );

    private final TransactionTemplate transactionTemplate;
    private final IntegrationSyncRunRepository syncRunRepository;
    private final IntegrationConnectionRepository connectionRepository;
    private final IntegrationProviderRepository providerRepository;
    private final IntegrationAdapterRegistry adapterRegistry;
    private final IntegrationContextFactory contextFactory;
    private final IntegrationOutboxPublisher outboxPublisher;
    private final Clock clock;

    public SyncRunExecutor(
            PlatformTransactionManager transactionManager,
            IntegrationSyncRunRepository syncRunRepository,
            IntegrationConnectionRepository connectionRepository,
            IntegrationProviderRepository providerRepository,
            IntegrationAdapterRegistry adapterRegistry,
            IntegrationContextFactory contextFactory,
            IntegrationOutboxPublisher outboxPublisher,
            Clock clock
    ) {
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.syncRunRepository = syncRunRepository;
        this.connectionRepository = connectionRepository;
        this.providerRepository = providerRepository;
        this.adapterRegistry = adapterRegistry;
        this.contextFactory = contextFactory;
        this.outboxPublisher = outboxPublisher;
        this.clock = clock;
    }

    public void execute(UUID workspaceId, UUID syncRunId) {
        if (workspaceId == null || syncRunId == null) {
            return;
        }
        ClaimedRun claimed = transactionTemplate.execute(
                status -> claim(workspaceId, syncRunId)
        );
        if (claimed == null) {
            return;
        }

        SyncResult result;
        try {
            result = claimed.adapter().sync(
                    claimed.context(),
                    new IntegrationSyncRequest(
                            syncRunId,
                            claimed.run().getWindowStart(),
                            claimed.run().getWindowEnd(),
                            claimed.run().getCursorBefore()
                    )
            );
        } catch (IntegrationHttpException exception) {
            result = SyncResult.failed(
                    exception.errorCode(),
                    safeSummary(exception.getMessage())
            );
        } catch (RuntimeException exception) {
            log.warn(
                    "Integration adapter failed: syncRunId={} provider={} error={}",
                    syncRunId,
                    claimed.context().providerCode(),
                    exception.getClass().getSimpleName()
            );
            result = SyncResult.failed(
                    "INTERNAL_ERROR",
                    "Adapter execution failed"
            );
        }
        if (result == null) {
            result = SyncResult.failed(
                    "INVALID_PAYLOAD",
                    "Adapter returned no sync result"
            );
        }

        SyncResult finalResult = result;
        transactionTemplate.executeWithoutResult(
                status -> finalizeRun(workspaceId, syncRunId, finalResult)
        );
    }

    private ClaimedRun claim(UUID workspaceId, UUID syncRunId) {
        IntegrationSyncRun run = syncRunRepository
                .findByIdAndWorkspaceIdForUpdate(syncRunId, workspaceId)
                .orElse(null);
        if (run == null || run.getStatus() != SyncRunStatus.QUEUED) {
            return null;
        }
        Instant now = clock.instant();
        UUID connectionId = run.getConnectionId();
        if (connectionId == null) {
            run.markRunning(now);
            applyResult(run, SyncResult.failed(
                    "UNSUPPORTED",
                    "Sync target is not supported in Phase 1"
            ), now);
            return null;
        }
        IntegrationConnection connection = connectionRepository
                .findByIdAndWorkspaceIdForUpdate(connectionId, workspaceId)
                .orElse(null);
        if (connection == null
                || connection.getStatus() == ConnectionStatus.DISABLED) {
            run.markRunning(now);
            applyResult(run, SyncResult.failed(
                    "INVALID_INTEGRATION_STATE",
                    "Connection is not available for sync"
            ), now);
            return null;
        }
        IntegrationProvider provider = providerRepository
                .findById(connection.getProviderId())
                .orElse(null);
        IntegrationAdapter adapter = provider == null
                ? null
                : adapterRegistry.find(provider.getCode()).orElse(null);
        if (adapter == null) {
            run.markRunning(now);
            applyResult(run, SyncResult.failed(
                    "UNSUPPORTED",
                    "No adapter is registered for this provider"
            ), now);
            return null;
        }

        IntegrationContext context;
        try {
            contextFactory.requireRequiredCredentials(
                    workspaceId,
                    connection,
                    adapter
            );
            context = contextFactory.buildContext(
                    workspaceId,
                    connection,
                    provider,
                    adapter
            );
        } catch (CredentialNotConfiguredException exception) {
            run.markRunning(now);
            applyResult(run, SyncResult.failed(
                    "CREDENTIAL_NOT_CONFIGURED",
                    "Active credential is required before sync"
            ), now);
            return null;
        } catch (RuntimeException exception) {
            run.markRunning(now);
            applyResult(run, SyncResult.failed(
                    "DATA_INTEGRITY_ERROR",
                    "Stored credential could not be used"
            ), now);
            return null;
        }

        run.markRunning(now);
        syncRunRepository.saveAndFlush(run);
        return new ClaimedRun(run, adapter, context);
    }

    private void finalizeRun(UUID workspaceId, UUID syncRunId, SyncResult result) {
        IntegrationSyncRun run = syncRunRepository
                .findByIdAndWorkspaceIdForUpdate(syncRunId, workspaceId)
                .orElse(null);
        if (run == null || run.getStatus() != SyncRunStatus.RUNNING) {
            return;
        }
        applyResult(run, result, clock.instant());
    }

    private void applyResult(
            IntegrationSyncRun run,
            SyncResult result,
            Instant now
    ) {
        String errorCode = truncate(result.errorCode(), 60);
        String errorSummary = truncate(
                safeSummary(result.errorSummary()),
                500
        );
        run.finish(
                result.status(),
                result.fetched(),
                result.created(),
                result.updated(),
                result.skipped(),
                result.failed(),
                result.cursorAfter(),
                errorCode,
                errorSummary,
                now
        );
        syncRunRepository.saveAndFlush(run);

        UUID workspaceId = run.getWorkspaceId();
        UUID connectionId = run.getConnectionId();
        if (connectionId != null) {
            connectionRepository
                    .findByIdAndWorkspaceIdForUpdate(connectionId, workspaceId)
                    .ifPresent(connection -> {
                        boolean success = result.status() == SyncRunStatus.SUCCEEDED
                                || result.status() == SyncRunStatus.PARTIAL;
                        boolean connectionError = !success
                                && errorCode != null
                                && CONNECTION_ERROR_CODES.contains(errorCode);
                        connection.recordSyncAttempt(
                                now,
                                success,
                                errorCode,
                                errorSummary,
                                connectionError,
                                null
                        );
                        connectionRepository.saveAndFlush(connection);
                    });
        }
        outboxPublisher.publishSyncFinished(run);
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() <= maxLength
                ? trimmed
                : trimmed.substring(0, maxLength);
    }

    private static String safeSummary(String summary) {
        if (summary == null) {
            return null;
        }
        String collapsed = summary.replaceAll("\\s+", " ").trim();
        return collapsed.isEmpty() ? null : collapsed;
    }

    private record ClaimedRun(
            IntegrationSyncRun run,
            IntegrationAdapter adapter,
            IntegrationContext context
    ) {
    }
}
