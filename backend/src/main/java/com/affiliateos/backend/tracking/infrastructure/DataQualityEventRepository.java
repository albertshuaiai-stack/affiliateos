package com.affiliateos.backend.tracking.infrastructure;

import com.affiliateos.backend.tracking.domain.DataQualityEvent;

import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DataQualityEventRepository extends Repository<DataQualityEvent, UUID> {

    DataQualityEvent save(DataQualityEvent event);

    DataQualityEvent saveAndFlush(DataQualityEvent event);

    Optional<DataQualityEvent> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    Optional<DataQualityEvent> findByWorkspaceIdAndDedupeKey(UUID workspaceId, String dedupeKey);

    boolean existsByWorkspaceIdAndDedupeKey(UUID workspaceId, String dedupeKey);

    List<DataQualityEvent> findAllByWorkspaceIdOrderByDetectedAtDesc(UUID workspaceId, Pageable pageable);

    List<DataQualityEvent> findAllByWorkspaceIdAndCodeAndResolvedAtIsNullOrderByDetectedAtDesc(
            UUID workspaceId, String code);
}
