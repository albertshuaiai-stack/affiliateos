package com.affiliateos.backend.ai.infrastructure;

import com.affiliateos.backend.ai.domain.ModelUsageRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface ModelUsageRecordRepository extends JpaRepository<ModelUsageRecord, UUID> {

    List<ModelUsageRecord> findByRunIdOrderByOccurredAtAsc(UUID runId);

    List<ModelUsageRecord> findByWorkspaceIdAndOccurredAtBetweenOrderByOccurredAtAsc(
            UUID workspaceId, Instant from, Instant to);
}
