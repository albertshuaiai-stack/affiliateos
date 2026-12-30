package com.affiliateos.backend.tracking.infrastructure;

import com.affiliateos.backend.tracking.domain.ConversionStatusHistory;

import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.UUID;

/** Append-only history: no update/delete is exposed. */
public interface ConversionStatusHistoryRepository extends Repository<ConversionStatusHistory, UUID> {

    ConversionStatusHistory save(ConversionStatusHistory history);

    ConversionStatusHistory saveAndFlush(ConversionStatusHistory history);

    List<ConversionStatusHistory> findAllByWorkspaceIdAndConversionIdOrderByCreatedAtAsc(
            UUID workspaceId, UUID conversionId);
}
