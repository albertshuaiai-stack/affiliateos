package com.affiliateos.backend.automation.infrastructure;

import com.affiliateos.backend.automation.domain.TaskRun;
import com.affiliateos.backend.automation.domain.TaskRunStatus;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TaskRunRepository extends JpaRepository<TaskRun, UUID>, JpaSpecificationExecutor<TaskRun> {

    Optional<TaskRun> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    boolean existsByWorkspaceIdAndIdempotencyKey(UUID workspaceId, String idempotencyKey);

    Optional<TaskRun> findByWorkspaceIdAndIdempotencyKey(UUID workspaceId, String idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("""
            select t from TaskRun t
            where t.status in (
                com.affiliateos.backend.automation.domain.TaskRunStatus.PENDING,
                com.affiliateos.backend.automation.domain.TaskRunStatus.FAILED)
              and (t.availableAt is null or t.availableAt <= :now)
            order by t.createdAt asc, t.id asc
            """)
    List<TaskRun> findClaimable(@Param("now") Instant now, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("""
            select t from TaskRun t
            where t.status = com.affiliateos.backend.automation.domain.TaskRunStatus.RUNNING
              and (
                (t.lockedUntil is not null and t.lockedUntil < :now)
                or (t.deadlineAt is not null and t.deadlineAt < :now)
              )
            order by t.id asc
            """)
    List<TaskRun> findExpiredLeases(@Param("now") Instant now);

    long countByStatus(TaskRunStatus status);

    @Query("""
            select min(t.createdAt) from TaskRun t
            where t.status in (
                com.affiliateos.backend.automation.domain.TaskRunStatus.PENDING,
                com.affiliateos.backend.automation.domain.TaskRunStatus.FAILED)
            """)
    Instant findOldestPendingCreatedAt();
}
