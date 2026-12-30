package com.affiliateos.backend.automation.infrastructure;

import com.affiliateos.backend.automation.domain.ScheduledJob;
import com.affiliateos.backend.automation.domain.ScheduledJobStatus;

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

public interface ScheduledJobRepository extends JpaRepository<ScheduledJob, UUID>, JpaSpecificationExecutor<ScheduledJob> {

    Optional<ScheduledJob> findByWorkspaceIdAndTaskKey(UUID workspaceId, String taskKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("""
            select j from ScheduledJob j
            where j.status = com.affiliateos.backend.automation.domain.ScheduledJobStatus.ACTIVE
              and (
                (j.jobKind = com.affiliateos.backend.automation.domain.ScheduledJobKind.CRON
                    and j.nextRunAt is not null and j.nextRunAt <= :now)
                or (j.jobKind = com.affiliateos.backend.automation.domain.ScheduledJobKind.ONE_OFF
                    and j.runAt is not null and j.runAt <= :now)
              )
            order by j.id asc
            """)
    List<ScheduledJob> findDue(@Param("now") Instant now, Pageable pageable);

    long countByStatus(ScheduledJobStatus status);
}
