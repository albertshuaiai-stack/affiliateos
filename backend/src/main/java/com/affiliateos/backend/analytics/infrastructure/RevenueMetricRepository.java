package com.affiliateos.backend.analytics.infrastructure;

import com.affiliateos.backend.analytics.domain.RevenueMetric;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface RevenueMetricRepository extends JpaRepository<RevenueMetric, UUID> {

    List<RevenueMetric> findAllByWorkspaceIdAndMetricDateBetweenOrderByMetricDateAscCurrencyAscStatusAscOfferIdAscNetworkAccountIdAsc(
            UUID workspaceId, LocalDate from, LocalDate to);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from RevenueMetric m where m.workspaceId = :workspaceId and m.metricDate = :metricDate")
    void deleteForDay(@Param("workspaceId") UUID workspaceId, @Param("metricDate") LocalDate metricDate);
}
