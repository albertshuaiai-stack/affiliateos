package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.tracking.application.TrackingViews.FreshnessScanResult;
import com.affiliateos.backend.tracking.domain.DataQualityEvent;
import com.affiliateos.backend.tracking.domain.DataSyncState;
import com.affiliateos.backend.tracking.domain.QualitySeverity;
import com.affiliateos.backend.tracking.domain.SyncStatus;
import com.affiliateos.backend.tracking.infrastructure.DataQualityEventRepository;
import com.affiliateos.backend.tracking.infrastructure.DataSyncStateRepository;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * Freshness threshold scan (4.6 §15.5): FRESH when the last successful ingest is
 * within stale-after-seconds; STALE beyond that; DISCONNECTED beyond
 * disconnected-after-seconds; UNKNOWN when no success has been recorded yet.
 * Transitions record STALE_FEED / DISCONNECTED_ACCOUNT quality events (dedupe per
 * account and UTC day).
 */
@Service
public class FreshnessService {

    private final DataSyncStateRepository syncStateRepository;
    private final DataQualityEventRepository qualityEventRepository;
    private final Clock clock;
    private final long staleAfterSeconds;
    private final long disconnectedAfterSeconds;

    public FreshnessService(
            DataSyncStateRepository syncStateRepository,
            DataQualityEventRepository qualityEventRepository,
            Clock clock,
            @Value("${affiliateos.tracking.sync.stale-after-seconds:3600}") long staleAfterSeconds,
            @Value("${affiliateos.tracking.sync.disconnected-after-seconds:86400}") long disconnectedAfterSeconds
    ) {
        this.syncStateRepository = syncStateRepository;
        this.qualityEventRepository = qualityEventRepository;
        this.clock = clock;
        this.staleAfterSeconds = staleAfterSeconds;
        this.disconnectedAfterSeconds = disconnectedAfterSeconds;
    }

    @Transactional
    public FreshnessScanResult scan(UUID workspaceId) {
        Instant now = clock.instant();
        List<DataSyncState> states = syncStateRepository.findAllByWorkspaceIdOrderByUpdatedAtAsc(workspaceId);
        int fresh = 0;
        int stale = 0;
        int disconnected = 0;
        int unknown = 0;
        LocalDate utcDay = LocalDate.now(clock.withZone(ZoneOffset.UTC));
        for (DataSyncState state : states) {
            SyncStatus previous = state.getStatus();
            SyncStatus next = evaluate(state.getLastSuccessAt(), now);
            if (next != previous) {
                state.changeStatus(next, now);
                syncStateRepository.saveAndFlush(state);
            }
            // Daily alert semantics: a persistently stale/disconnected account records one quality event
            // per account and UTC day (dedupe key), independent of status transitions.
            if (next == SyncStatus.STALE) {
                recordQuality(workspaceId, state, "STALE_FEED", QualitySeverity.WARN,
                        "feed has not delivered data within the stale threshold",
                        "STALE_FEED:" + state.getTrafficSourceAccountId() + ":" + utcDay, now);
            } else if (next == SyncStatus.DISCONNECTED) {
                recordQuality(workspaceId, state, "DISCONNECTED_ACCOUNT", QualitySeverity.ERROR,
                        "feed has not delivered data within the disconnect threshold",
                        "DISCONNECTED_ACCOUNT:" + state.getTrafficSourceAccountId() + ":" + utcDay, now);
            }
            switch (next) {
                case FRESH -> fresh++;
                case STALE -> stale++;
                case DISCONNECTED -> disconnected++;
                default -> unknown++;
            }
        }
        return new FreshnessScanResult(states.size(), fresh, stale, disconnected, unknown);
    }

    private SyncStatus evaluate(Instant lastSuccessAt, Instant now) {
        if (lastSuccessAt == null) {
            return SyncStatus.UNKNOWN;
        }
        long age = Duration.between(lastSuccessAt, now).getSeconds();
        if (age > disconnectedAfterSeconds) {
            return SyncStatus.DISCONNECTED;
        }
        if (age > staleAfterSeconds) {
            return SyncStatus.STALE;
        }
        return SyncStatus.FRESH;
    }

    private void recordQuality(UUID workspaceId, DataSyncState state, String code, QualitySeverity severity,
                               String message, String dedupeKey, Instant now) {
        if (qualityEventRepository.existsByWorkspaceIdAndDedupeKey(workspaceId, dedupeKey)) {
            return;
        }
        qualityEventRepository.save(DataQualityEvent.create(
                workspaceId, state.getTrafficSource(), state.getTrafficSourceAccountId(), null,
                "TRAFFIC_SOURCE_ACCOUNT", state.getTrafficSourceAccountId(), code, severity, message, null,
                dedupeKey, now));
    }
}
