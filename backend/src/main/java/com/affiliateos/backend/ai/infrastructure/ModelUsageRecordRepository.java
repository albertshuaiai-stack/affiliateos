package com.affiliateos.backend.ai.infrastructure;

import com.affiliateos.backend.ai.domain.ModelUsageRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public interface ModelUsageRecordRepository extends JpaRepository<ModelUsageRecord, UUID> {

    List<ModelUsageRecord> findByRunIdOrderByOccurredAtAsc(UUID runId);

    List<ModelUsageRecord> findByWorkspaceIdAndOccurredAtBetweenOrderByOccurredAtAsc(
            UUID workspaceId, Instant from, Instant to);

    /**
     * Usage summary grouped by provider/model/currency. NULL-safe sums for the
     * optional cached/reasoning token columns (P1-07). Returns rows of
     * [provider, model, currency, sum(promptTokens), sum(completionTokens),
     *  sum(totalTokens), sum(cachedInputTokens), sum(reasoningTokens),
     *  sum(costAmount), count].
     */
    @Query("""
            select u.provider, u.model, u.costCurrency,
                   sum(u.promptTokens), sum(u.completionTokens), sum(u.totalTokens),
                   sum(u.cachedInputTokens), sum(u.reasoningTokens), sum(u.costAmount), count(u)
            from ModelUsageRecord u
            where u.workspaceId = :workspaceId and u.occurredAt >= :from and u.occurredAt < :to
            group by u.provider, u.model, u.costCurrency
            order by u.model asc, u.provider asc, u.costCurrency asc
            """)
    List<Object[]> summarize(
            @Param("workspaceId") UUID workspaceId,
            @Param("from") Instant from,
            @Param("to") Instant to);

    /** PB-3 retention: usage rows older than the cutoff (count / batched delete). */
    @Query(value = "SELECT COUNT(*) FROM model_usage_records WHERE occurred_at < :cutoff", nativeQuery = true)
    long countExpired(@Param("cutoff") OffsetDateTime cutoff);

    @Modifying
    @Query(value = "DELETE FROM model_usage_records WHERE id IN ("
            + "SELECT id FROM model_usage_records WHERE occurred_at < :cutoff LIMIT :batch)", nativeQuery = true)
    int deleteExpired(@Param("cutoff") OffsetDateTime cutoff, @Param("batch") int batch);
}
