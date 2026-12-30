package com.affiliateos.backend.tracking.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Public read-only conversion contract for 4.7/4.10 (4.6 §9 / §15.11 A1/A2).
 * DTO only (no entities/repositories leaked); tenant-scoped, read-only, no locks.
 * campaignLocalDate is the attribution date in the Google Ads account timezone
 * (null when unmatched / timezone unknown); metric_date for 4.7 is
 * campaignLocalDate (or falls back to the UTC conversion date when null).
 */
public interface ConversionReadPort {

    Optional<ConversionSnapshot> findById(UUID workspaceId, UUID conversionId);

    /**
     * Cursor page ordered by (campaignLocalDate, id) ascending. Rows with a null
     * campaignLocalDate are not part of this list. cursor is opaque (return
     * nextCursor from the previous page); limit is clamped to 1..100.
     */
    ConversionPage listByCampaignLocalDate(
            UUID workspaceId,
            LocalDate from,
            LocalDate to,
            String cursor,
            int limit);

    /** Same semantics as listByCampaignLocalDate (metric_date == campaign_local_date). */
    default ConversionPage listByMetricDate(
            UUID workspaceId,
            LocalDate from,
            LocalDate to,
            String cursor,
            int limit) {
        return listByCampaignLocalDate(workspaceId, from, to, cursor, limit);
    }

    record ConversionSnapshot(
            UUID workspaceId,
            UUID conversionId,
            UUID networkAccountId,
            UUID offerId,
            UUID campaignId,
            UUID adgroupId,
            String status,
            Instant conversionTime,
            LocalDate campaignLocalDate,
            BigDecimal amount,
            String amountCurrency,
            BigDecimal commissionAmount,
            String commissionCurrency,
            int attributionVersion,
            String attributionModelVersion,
            Instant receivedAt,
            boolean isTest,
            String matchStatus,
            String attributionLevel,
            String externalAccountId,
            String externalCampaignId,
            String externalAdgroupId
    ) {
    }

    record ConversionPage(List<ConversionSnapshot> items, String nextCursor, boolean hasMore) {
    }
}
