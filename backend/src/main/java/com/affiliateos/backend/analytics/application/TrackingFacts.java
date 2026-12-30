package com.affiliateos.backend.analytics.application;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Read-only projection of 4.6 Tracking facts used by the 4.10.2 aggregation
 * (4.10 §9 read contract: 4.10 reads 4.6 tables with read-only SQL, no
 * entities/repositories of 4.6 are referenced and 4.10 never writes them).
 * campaign_local_date is the attribution day; unmatched conversions carry a
 * UTC-day bucket date and are excluded from KPIs (daily.unmatched_*).
 */
public record TrackingFacts(
        List<CostFact> costs,
        List<ConversionFact> conversions,
        List<MappingFact> mappings,
        List<CampaignFact> campaigns,
        List<OfferFact> offers,
        List<AccountFact> accounts,
        List<FxFact> fxRates
) {

    public record CostFact(
            LocalDate reportDate,
            String currency,
            String customerId,
            String externalCampaignId,
            String externalAdgroupId,
            long impressions,
            long clicks,
            BigDecimal cost
    ) {
    }

    public record ConversionFact(
            LocalDate metricDate,
            boolean attributed,
            String status,
            String matchStatus,
            BigDecimal commissionAmount,
            String commissionCurrency,
            UUID campaignId,
            UUID offerId,
            String externalAccountId
    ) {
    }

    public record MappingFact(
            String externalAccountId,
            String externalCampaignId,
            String externalAdgroupId,
            UUID campaignId,
            UUID offerId
    ) {
    }

    public record CampaignFact(
            UUID id,
            String name,
            UUID contentAssetId,
            String channelCode
    ) {
    }

    public record OfferFact(UUID id, String name) {
    }

    public record AccountFact(String externalAccountId, String currency) {
    }

    public record FxFact(
            String baseCurrency,
            String quoteCurrency,
            LocalDate effectiveFrom,
            int version,
            BigDecimal rate
    ) {
    }
}
