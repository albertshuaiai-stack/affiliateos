package com.affiliateos.backend.tracking.infrastructure;

import com.affiliateos.backend.tracking.domain.ReconciliationRecord;

import org.springframework.data.repository.Repository;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Snapshots are immutable: INSERT + scoped SELECT only. */
public interface ReconciliationRecordRepository
        extends Repository<ReconciliationRecord, UUID> {

    ReconciliationRecord save(ReconciliationRecord record);

    ReconciliationRecord saveAndFlush(ReconciliationRecord record);

    Optional<ReconciliationRecord> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    List<ReconciliationRecord> findAllByWorkspaceIdAndReportDateBetweenOrderByReportDateDescAsOfDesc(
            UUID workspaceId, LocalDate from, LocalDate to);

    List<ReconciliationRecord> findAllByWorkspaceIdAndReportDateBetweenOrderByReportDateDescAsOfDescIdAsc(
            UUID workspaceId, LocalDate from, LocalDate to);

    boolean existsByWorkspaceIdAndGoogleAdsCustomerIdAndGoogleAdsCampaignIdAndGoogleAdsAdgroupIdAndReportDateAndAsOf(
            UUID workspaceId, String googleAdsCustomerId, String googleAdsCampaignId,
            String googleAdsAdgroupId, LocalDate reportDate, Instant asOf);
}
