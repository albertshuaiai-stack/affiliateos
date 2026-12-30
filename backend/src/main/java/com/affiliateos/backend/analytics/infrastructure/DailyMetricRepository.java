package com.affiliateos.backend.analytics.infrastructure;

import com.affiliateos.backend.analytics.domain.DailyMetric;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DailyMetricRepository extends JpaRepository<DailyMetric, UUID> {

    List<DailyMetric> findAllByWorkspaceIdAndMetricDateBetweenOrderByMetricDateAscCurrencyAsc(
            UUID workspaceId, LocalDate from, LocalDate to);

    Optional<DailyMetric> findFirstByWorkspaceIdOrderByMetricDateDesc(UUID workspaceId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from DailyMetric m where m.workspaceId = :workspaceId and m.metricDate = :metricDate")
    void deleteForDay(@Param("workspaceId") UUID workspaceId, @Param("metricDate") LocalDate metricDate);
}
