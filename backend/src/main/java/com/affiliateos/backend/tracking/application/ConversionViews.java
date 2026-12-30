package com.affiliateos.backend.tracking.application;

import com.affiliateos.backend.tracking.domain.AttributionRecord;
import com.affiliateos.backend.tracking.domain.Conversion;
import com.affiliateos.backend.tracking.domain.ConversionStatusHistory;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Read views for the management conversion APIs (no entities/repositories leak). */
public final class ConversionViews {

    private ConversionViews() {
    }

    public record ConversionView(
            UUID id,
            UUID workspaceId,
            UUID networkAccountId,
            String externalConversionId,
            String externalOrderId,
            String status,
            String matchStatus,
            String attributionLevel,
            String trafficSource,
            String externalAccountId,
            String externalCampaignId,
            String externalAdgroupId,
            String externalAdId,
            String externalClickId,
            UUID campaignId,
            UUID adgroupId,
            UUID offerId,
            LocalDate campaignLocalDate,
            BigDecimal amount,
            String amountCurrency,
            BigDecimal commissionAmount,
            String commissionCurrency,
            Instant conversionTime,
            Instant receivedAt,
            Instant lastEventAt,
            boolean isTest,
            int attributionVersion,
            String attributionModelVersion,
            String attributionMethod,
            String attributionWindow,
            UUID firstWebhookEventId,
            UUID lastWebhookEventId,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static ConversionView from(Conversion c) {
            return new ConversionView(
                    c.getId(), c.getWorkspaceId(), c.getNetworkAccountId(), c.getExternalConversionId(),
                    c.getExternalOrderId(), c.getStatus().name(), c.getMatchStatus().name(),
                    c.getAttributionLevel().name(), c.getTrafficSource(), c.getExternalAccountId(),
                    c.getExternalCampaignId(), c.getExternalAdgroupId(), c.getExternalAdId(),
                    c.getExternalClickId(), c.getCampaignId(), c.getAdgroupId(), c.getOfferId(),
                    c.getCampaignLocalDate(), c.getAmount(), c.getAmountCurrency(), c.getCommissionAmount(),
                    c.getCommissionCurrency(), c.getConversionTime(), c.getReceivedAt(), c.getLastEventAt(),
                    c.isTest(), c.getAttributionVersion(), c.getAttributionModelVersion(),
                    c.getAttributionMethod().name(), c.getAttributionWindow(), c.getFirstWebhookEventId(),
                    c.getLastWebhookEventId(), c.getCreatedAt(), c.getUpdatedAt());
        }
    }

    public record AttributionView(
            UUID id,
            UUID conversionId,
            int attributionVersion,
            boolean isCurrent,
            String trafficSource,
            String externalAccountId,
            String externalCampaignId,
            String externalAdgroupId,
            String externalAdId,
            String externalClickId,
            UUID campaignId,
            UUID adgroupId,
            UUID internalAdId,
            UUID offerId,
            String attributionLevel,
            String attributionStatus,
            String attributionMethod,
            String attributionWindow,
            String attributionModelVersion,
            String ruleVersion,
            String rawSubid,
            String rawSubid2,
            Instant matchedAt,
            Instant createdAt
    ) {
        public static AttributionView from(AttributionRecord r) {
            return new AttributionView(
                    r.getId(), r.getConversionId(), r.getAttributionVersion(), r.isCurrent(),
                    r.getTrafficSource(), r.getExternalAccountId(), r.getExternalCampaignId(),
                    r.getExternalAdgroupId(), r.getExternalAdId(), r.getExternalClickId(), r.getCampaignId(),
                    r.getAdgroupId(), r.getInternalAdId(), r.getOfferId(), r.getAttributionLevel().name(),
                    r.getAttributionStatus().name(), r.getAttributionMethod().name(), r.getAttributionWindow(),
                    r.getAttributionModelVersion(), r.getRuleVersion(), r.getRawSubid(), r.getRawSubid2(),
                    r.getMatchedAt(), r.getCreatedAt());
        }
    }

    public record StatusHistoryView(
            UUID id,
            UUID conversionId,
            String fromStatus,
            String toStatus,
            UUID sourceWebhookEventId,
            String reason,
            Instant occurredAt,
            Instant createdAt
    ) {
        public static StatusHistoryView from(ConversionStatusHistory h) {
            return new StatusHistoryView(
                    h.getId(), h.getConversionId(), h.getFromStatus() == null ? null : h.getFromStatus().name(),
                    h.getToStatus().name(), h.getSourceWebhookEventId(), h.getReason(), h.getOccurredAt(),
                    h.getCreatedAt());
        }
    }

    public record ConversionPage(
            List<ConversionView> content,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {
    }

    public record ConversionDetail(
            ConversionView conversion,
            AttributionView currentAttribution,
            List<StatusHistoryView> statusHistory
    ) {
    }

    public record RematchResult(
            int tried,
            int matched,
            int unmatched,
            int ambiguous,
            int changed,
            boolean truncated
    ) {
    }
}
