package com.affiliateos.backend.tracking.infrastructure;

import com.affiliateos.backend.tracking.domain.GoogleAdsDailyMetric;

import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.repository.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Scoped-only repository; unique cell is guarded by the DB constraint. */
public interface GoogleAdsDailyMetricRepository
        extends Repository<GoogleAdsDailyMetric, UUID>, JpaSpecificationExecutor<GoogleAdsDailyMetric> {

    GoogleAdsDailyMetric save(GoogleAdsDailyMetric metric);

    GoogleAdsDailyMetric saveAndFlush(GoogleAdsDailyMetric metric);

    Optional<GoogleAdsDailyMetric> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    Optional<GoogleAdsDailyMetric> findByWorkspaceIdAndGoogleAdsCustomerIdAndGoogleAdsCampaignIdAndGoogleAdsAdgroupIdAndReportDate(
            UUID workspaceId, String googleAdsCustomerId, String googleAdsCampaignId,
            String googleAdsAdgroupId, LocalDate reportDate);

    List<GoogleAdsDailyMetric> findAllByWorkspaceIdAndReportDateBetweenOrderByReportDateAsc(
            UUID workspaceId, LocalDate from, LocalDate to);
}
