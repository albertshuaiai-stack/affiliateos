package com.affiliateos.backend.tracking.infrastructure;

import com.affiliateos.backend.tracking.domain.AttributionRecord;

import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Versioned attribution rows: insert new versions, deactivate the previous one (UPDATE is_current only). */
public interface AttributionRecordRepository extends Repository<AttributionRecord, UUID> {

    AttributionRecord save(AttributionRecord record);

    AttributionRecord saveAndFlush(AttributionRecord record);

    Optional<AttributionRecord> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    Optional<AttributionRecord> findByWorkspaceIdAndConversionIdAndCurrentTrue(UUID workspaceId, UUID conversionId);

    List<AttributionRecord> findAllByWorkspaceIdAndConversionIdOrderByAttributionVersionDesc(
            UUID workspaceId, UUID conversionId);

    boolean existsByWorkspaceIdAndConversionIdAndAttributionVersion(
            UUID workspaceId, UUID conversionId, int attributionVersion);

    long countByWorkspaceIdAndConversionId(UUID workspaceId, UUID conversionId);
}
