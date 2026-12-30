package com.affiliateos.backend.automation.infrastructure;

import com.affiliateos.backend.automation.domain.OutboxEventRecord;
import com.affiliateos.backend.automation.domain.OutboxEventStatus;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.QueryHint;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OutboxEventRepository extends JpaRepository<OutboxEventRecord, UUID> {

    Optional<OutboxEventRecord> findByWorkspaceIdAndEventTypeAndDedupeKey(
            UUID workspaceId,
            String eventType,
            String dedupeKey
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("""
            select e from OutboxEventRecord e
            where e.status in (
                com.affiliateos.backend.automation.domain.OutboxEventStatus.PENDING,
                com.affiliateos.backend.automation.domain.OutboxEventStatus.FAILED)
              and e.availableAt <= :now
            order by e.createdAt asc, e.id asc
            """)
    List<OutboxEventRecord> findClaimable(@Param("now") Instant now, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("""
            select e from OutboxEventRecord e
            where e.status = com.affiliateos.backend.automation.domain.OutboxEventStatus.PROCESSING
              and e.lockedUntil is not null
              and e.lockedUntil < :now
            order by e.id asc
            """)
    List<OutboxEventRecord> findExpiredLeases(@Param("now") Instant now);

    long countByStatus(OutboxEventStatus status);

    @Query("""
            select min(e.createdAt) from OutboxEventRecord e
            where e.status in (
                com.affiliateos.backend.automation.domain.OutboxEventStatus.PENDING,
                com.affiliateos.backend.automation.domain.OutboxEventStatus.FAILED)
            """)
    Instant findOldestPendingCreatedAt();
}
