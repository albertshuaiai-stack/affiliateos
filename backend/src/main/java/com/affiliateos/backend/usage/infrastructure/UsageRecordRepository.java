package com.affiliateos.backend.usage.infrastructure;

import com.affiliateos.backend.usage.domain.UsageRecord;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface UsageRecordRepository
        extends JpaRepository<UsageRecord, UUID>,
        JpaSpecificationExecutor<UsageRecord> {

    Optional<UsageRecord> findByWorkspaceIdAndMetricAndIdempotencyKey(
            UUID workspaceId,
            String metric,
            String idempotencyKey
    );

    boolean existsByWorkspaceIdAndMetricAndIdempotencyKey(
            UUID workspaceId,
            String metric,
            String idempotencyKey
    );

    @Query("""
            SELECT COALESCE(SUM(u.quantity), 0)
            FROM UsageRecord u
            WHERE u.workspaceId = :workspaceId
              AND u.metric = :metric
              AND u.occurredAt >= :fromTime
              AND u.occurredAt < :toTime
            """)
    BigDecimal sumQuantity(
            @Param("workspaceId") UUID workspaceId,
            @Param("metric") String metric,
            @Param("fromTime") Instant fromTime,
            @Param("toTime") Instant toTime
    );
}
