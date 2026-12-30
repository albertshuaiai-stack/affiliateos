package com.affiliateos.backend.tracking.infrastructure;

import com.affiliateos.backend.tracking.domain.GoogleAdsMetricBatch;

import org.springframework.data.repository.Repository;

import java.util.Optional;
import java.util.UUID;

/** Batch rows are immutable: save + scoped lookups only. */
public interface GoogleAdsMetricBatchRepository extends Repository<GoogleAdsMetricBatch, UUID> {

    GoogleAdsMetricBatch save(GoogleAdsMetricBatch batch);

    GoogleAdsMetricBatch saveAndFlush(GoogleAdsMetricBatch batch);

    Optional<GoogleAdsMetricBatch> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    Optional<GoogleAdsMetricBatch> findByWorkspaceIdAndTrafficSourceAccountIdAndBatchId(
            UUID workspaceId, UUID trafficSourceAccountId, UUID batchId);

    boolean existsByWorkspaceIdAndTrafficSourceAccountIdAndBatchId(
            UUID workspaceId, UUID trafficSourceAccountId, UUID batchId);
}
