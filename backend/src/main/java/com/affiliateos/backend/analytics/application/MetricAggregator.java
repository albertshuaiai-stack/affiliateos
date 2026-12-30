package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.application.TrackingFacts.CampaignFact;
import com.affiliateos.backend.analytics.application.TrackingFacts.ConversionFact;
import com.affiliateos.backend.analytics.application.TrackingFacts.CostFact;
import com.affiliateos.backend.analytics.application.TrackingFacts.FxFact;
import com.affiliateos.backend.analytics.application.TrackingFacts.MappingFact;
import com.affiliateos.backend.analytics.application.TrackingFacts.OfferFact;
import com.affiliateos.backend.analytics.domain.CampaignMetric;
import com.affiliateos.backend.analytics.domain.DailyMetric;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Pure aggregation from 4.6 tracking facts into daily_metrics /
 * campaign_metrics rows (4.10.2). Rules (4.10 §4.2, 指标词典 v1):
 * <ul>
 *   <li>cost/impressions/clicks come from google_ads_daily_metrics keyed by
 *       report_date (account-local day) + currency;</li>
 *   <li>attributed conversions = campaign_local_date not null and
 *       match_status = MATCHED and is_test = false; UNMATCHED / AMBIGUOUS go
 *       to daily.unmatched_* (original currency, not normalized) and never
 *       into KPIs;</li>
 *   <li>commission is normalized into the cost currency using 4.6 fx_rates
 *       (effective_from &lt;= metric_date and fetched_at &lt;= as_of, max
 *       version per pair/effective date); missing FX =&gt; amount 0 +
 *       MISSING_FX (never 1:1); more than one commission currency =&gt;
 *       amounts 0 + MULTI_CURRENCY;</li>
 *   <li>campaign dimensions are resolved through campaign_ad_mappings
 *       (exact adgroup match first, then campaign-level mapping); unmapped
 *       cost rows land in the NULL-dimension bucket with MISSING_MAPPING;</li>
 *   <li>conversions with no cost rows on their day create rows flagged
 *       MISSING_METRICS (daily/campaign) or NO_COST_CURRENCY (daily only,
 *       unmatched only); rows are flagged UNMATCHED_EXCLUDED when unmatched
 *       conversions were excluded from the daily row.</li>
 * </ul>
 */
public final class MetricAggregator {

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(MetricCalculator.SCALE, RoundingMode.HALF_UP);

    private MetricAggregator() {
    }

    public record Result(List<DailyMetric> dailyMetrics, List<CampaignMetric> campaignMetrics) {
    }

    public static Result aggregate(
            UUID workspaceId,
            LocalDate from,
            LocalDate to,
            TrackingFacts facts,
            UUID runId,
            String formulaVersion,
            Instant refreshedAt
    ) {
        Map<UUID, CampaignFact> campaigns = new HashMap<>();
        for (CampaignFact campaign : facts.campaigns()) {
            campaigns.put(campaign.id(), campaign);
        }
        Map<UUID, OfferFact> offers = new HashMap<>();
        for (OfferFact offer : facts.offers()) {
            offers.put(offer.id(), offer);
        }
        Map<String, String> accountCurrencies = new HashMap<>();
        for (TrackingFacts.AccountFact account : facts.accounts()) {
            accountCurrencies.put(account.externalAccountId(), account.currency());
        }
        MappingIndex mappingIndex = new MappingIndex(facts.mappings());
        FxIndex fxIndex = new FxIndex(facts.fxRates());

        TreeMap<LocalDate, TreeMap<String, DailyBucket>> dailyByDay = new TreeMap<>();
        Map<CampKey, CampaignBucket> campaignBuckets = new LinkedHashMap<>();

        // ---- pass 1: cost facts ----
        for (CostFact cost : facts.costs()) {
            if (cost.reportDate() == null || cost.currency() == null) {
                continue;
            }
            DailyBucket bucket = dailyBucket(dailyByDay, cost.reportDate(), cost.currency());
            bucket.hasCost = true;
            bucket.impressions += cost.impressions();
            bucket.clicks += cost.clicks();
            bucket.costAmount = bucket.costAmount.add(cost.cost());

            MappingFact mapping = mappingIndex.resolve(
                    cost.customerId(), cost.externalCampaignId(), cost.externalAdgroupId());
            if (mapping == null || !campaigns.containsKey(mapping.campaignId())) {
                CampKey key = new CampKey(cost.reportDate(), cost.currency(), null, null, null, null);
                CampaignBucket cb = campaignBucket(campaignBuckets, key, null, null);
                cb.hasCost = true;
                cb.flags.add("MISSING_MAPPING");
                cb.impressions += cost.impressions();
                cb.clicks += cost.clicks();
                cb.costAmount = cb.costAmount.add(cost.cost());
            } else {
                CampaignFact campaign = campaigns.get(mapping.campaignId());
                OfferFact offer = offers.get(mapping.offerId());
                CampKey key = new CampKey(
                        cost.reportDate(), cost.currency(), mapping.campaignId(), mapping.offerId(),
                        campaign.channelCode(), campaign.contentAssetId());
                CampaignBucket cb = campaignBucket(campaignBuckets, key, campaign, offer);
                cb.hasCost = true;
                cb.impressions += cost.impressions();
                cb.clicks += cost.clicks();
                cb.costAmount = cb.costAmount.add(cost.cost());
            }
        }

        // ---- pass 2: conversion facts ----
        Map<LocalDate, List<ConversionFact>> attributedByDay = new TreeMap<>();
        Map<LocalDate, Unmatched> unmatchedByDay = new TreeMap<>();
        for (ConversionFact conversion : facts.conversions()) {
            if (conversion.metricDate() == null) {
                continue;
            }
            if (!conversion.attributed()) {
                Unmatched unmatched = unmatchedByDay.computeIfAbsent(
                        conversion.metricDate(), key -> new Unmatched());
                unmatched.count++;
                if (conversion.commissionAmount() != null) {
                    unmatched.commission = unmatched.commission.add(conversion.commissionAmount());
                }
                continue;
            }
            attributedByDay.computeIfAbsent(conversion.metricDate(), key -> new ArrayList<>())
                    .add(conversion);
            if (conversion.campaignId() != null && campaigns.containsKey(conversion.campaignId())) {
                CampaignFact campaign = campaigns.get(conversion.campaignId());
                OfferFact offer = offers.get(conversion.offerId());
                String currency = conversionCurrency(
                        conversion, conversion.metricDate(), accountCurrencies, dailyByDay);
                CampKey key = new CampKey(
                        conversion.metricDate(), currency, conversion.campaignId(), conversion.offerId(),
                        campaign.channelCode(), campaign.contentAssetId());
                CampaignBucket cb = campaignBucket(campaignBuckets, key, campaign, offer);
                cb.conversions.add(conversion);
            }
        }

        // ---- build daily rows ----
        TreeSet<LocalDate> days = new TreeSet<>();
        days.addAll(dailyByDay.keySet());
        days.addAll(attributedByDay.keySet());
        days.addAll(unmatchedByDay.keySet());

        List<DailyMetric> dailyMetrics = new ArrayList<>();
        for (LocalDate day : days) {
            if (day.isBefore(from) || day.isAfter(to)) {
                continue;
            }
            TreeMap<String, DailyBucket> buckets = dailyByDay.computeIfAbsent(day, key -> new TreeMap<>());
            List<ConversionFact> attributed = attributedByDay.getOrDefault(day, List.of());
            Unmatched unmatched = unmatchedByDay.get(day);
            if (buckets.isEmpty()) {
                String currency = firstCurrency(attributed, unmatched, accountCurrencies);
                DailyBucket created = new DailyBucket();
                created.flags.add(unmatched != null ? "NO_COST_CURRENCY" : "MISSING_METRICS");
                buckets.put(currency, created);
            }
            boolean first = true;
            for (Map.Entry<String, DailyBucket> entry : buckets.entrySet()) {
                DailyBucket bucket = entry.getValue();
                Set<String> flags = new TreeSet<>(bucket.flags);
                if (!attributed.isEmpty() && !bucket.hasCost) {
                    flags.add("MISSING_METRICS");
                }
                if (unmatched != null && first) {
                    flags.add("UNMATCHED_EXCLUDED");
                }
                CommissionResult commissions = commissions(attributed, entry.getKey(), day, fxIndex, flags);
                int unmatchedConversions = unmatched != null && first ? unmatched.count : 0;
                BigDecimal unmatchedCommission = unmatched != null && first
                        ? unmatched.commission.setScale(MetricCalculator.SCALE, RoundingMode.HALF_UP)
                        : ZERO;
                dailyMetrics.add(DailyMetric.create(
                        workspaceId, day, entry.getKey(),
                        bucket.impressions, bucket.clicks,
                        bucket.costAmount.setScale(MetricCalculator.SCALE, RoundingMode.HALF_UP),
                        commissions.pending(), commissions.approved(),
                        commissions.rejected(), commissions.reversed(),
                        commissions.pendingAmount(), commissions.approvedAmount(),
                        commissions.rejectedAmount(), commissions.reversedAmount(),
                        unmatchedConversions, unmatchedCommission,
                        commissions.fxRate(),
                        new ArrayList<>(flags), formulaVersion, runId, refreshedAt
                ));
                first = false;
            }
        }

        // ---- build campaign rows ----
        List<Map.Entry<CampKey, CampaignBucket>> ordered = new ArrayList<>(campaignBuckets.entrySet());
        ordered.sort(Map.Entry.comparingByKey(CampKey.ORDER));
        List<CampaignMetric> campaignMetrics = new ArrayList<>();
        for (Map.Entry<CampKey, CampaignBucket> entry : ordered) {
            CampKey key = entry.getKey();
            if (key.day().isBefore(from) || key.day().isAfter(to)) {
                continue;
            }
            CampaignBucket bucket = entry.getValue();
            Set<String> flags = new TreeSet<>(bucket.flags);
            if (!bucket.conversions.isEmpty() && !bucket.hasCost) {
                flags.add("MISSING_METRICS");
            }
            CommissionResult commissions = commissions(bucket.conversions, key.currency(), key.day(), fxIndex, flags);
            campaignMetrics.add(CampaignMetric.create(
                    workspaceId, key.day(), key.currency(),
                    key.campaignId(), key.offerId(), key.channel(), key.contentAssetId(),
                    bucket.campaignName, bucket.offerName, bucket.channelLabel, null,
                    bucket.impressions, bucket.clicks,
                    bucket.costAmount.setScale(MetricCalculator.SCALE, RoundingMode.HALF_UP),
                    commissions.pending(), commissions.approved(),
                    commissions.rejected(), commissions.reversed(),
                    commissions.pendingAmount(), commissions.approvedAmount(),
                    commissions.rejectedAmount(), commissions.reversedAmount(),
                    commissions.fxRate(),
                    new ArrayList<>(flags), formulaVersion, runId, refreshedAt
            ));
        }
        return new Result(dailyMetrics, campaignMetrics);
    }

    private static String conversionCurrency(
            ConversionFact conversion,
            LocalDate day,
            Map<String, String> accountCurrencies,
            TreeMap<LocalDate, TreeMap<String, DailyBucket>> dailyByDay
    ) {
        String accountCurrency = conversion.externalAccountId() == null
                ? null : accountCurrencies.get(conversion.externalAccountId());
        if (accountCurrency != null) {
            return accountCurrency;
        }
        TreeMap<String, DailyBucket> buckets = dailyByDay.get(day);
        if (buckets != null && !buckets.isEmpty()) {
            return buckets.firstKey();
        }
        if (conversion.commissionCurrency() != null) {
            return conversion.commissionCurrency();
        }
        return "USD";
    }

    private static String firstCurrency(
            List<ConversionFact> attributed,
            Unmatched unmatched,
            Map<String, String> accountCurrencies
    ) {
        for (ConversionFact conversion : attributed) {
            if (conversion.externalAccountId() != null
                    && accountCurrencies.containsKey(conversion.externalAccountId())) {
                return accountCurrencies.get(conversion.externalAccountId());
            }
        }
        for (ConversionFact conversion : attributed) {
            if (conversion.commissionCurrency() != null) {
                return conversion.commissionCurrency();
            }
        }
        for (ConversionFact conversion : attributed) {
            if (conversion.externalAccountId() != null) {
                for (Map.Entry<String, String> entry : accountCurrencies.entrySet()) {
                    if (entry.getKey().equals(conversion.externalAccountId())) {
                        return entry.getValue();
                    }
                }
            }
        }
        return "USD";
    }

    private static DailyBucket dailyBucket(
            TreeMap<LocalDate, TreeMap<String, DailyBucket>> dailyByDay,
            LocalDate day,
            String currency
    ) {
        return dailyByDay.computeIfAbsent(day, key -> new TreeMap<>())
                .computeIfAbsent(currency, key -> new DailyBucket());
    }

    private static CampaignBucket campaignBucket(
            Map<CampKey, CampaignBucket> buckets,
            CampKey key,
            CampaignFact campaign,
            OfferFact offer
    ) {
        return buckets.computeIfAbsent(key, ignored -> {
            CampaignBucket bucket = new CampaignBucket();
            bucket.campaignName = campaign == null ? null : campaign.name();
            bucket.offerName = offer == null ? null : offer.name();
            bucket.channelLabel = campaign == null ? null : campaign.channelCode();
            return bucket;
        });
    }

    private static CommissionResult commissions(
            List<ConversionFact> conversions,
            String costCurrency,
            LocalDate day,
            FxIndex fxIndex,
            Set<String> flags
    ) {
        int pending = 0;
        int approved = 0;
        int rejected = 0;
        int reversed = 0;
        Set<String> currencies = new TreeSet<>();
        for (ConversionFact conversion : conversions) {
            switch (conversion.status() == null ? "" : conversion.status()) {
                case "PENDING" -> pending++;
                case "APPROVED" -> approved++;
                case "REJECTED" -> rejected++;
                case "REVERSED" -> reversed++;
                default -> {
                }
            }
            if (conversion.commissionAmount() != null && conversion.commissionCurrency() != null) {
                currencies.add(conversion.commissionCurrency());
            }
        }
        if (currencies.size() > 1) {
            flags.add("MULTI_CURRENCY");
            return new CommissionResult(pending, approved, rejected, reversed,
                    ZERO, ZERO, ZERO, ZERO, null);
        }
        String commissionCurrency = currencies.isEmpty() ? null : currencies.iterator().next();
        BigDecimal rawPending = BigDecimal.ZERO;
        BigDecimal rawApproved = BigDecimal.ZERO;
        BigDecimal rawRejected = BigDecimal.ZERO;
        BigDecimal rawReversed = BigDecimal.ZERO;
        for (ConversionFact conversion : conversions) {
            if (conversion.commissionAmount() == null) {
                continue;
            }
            switch (conversion.status() == null ? "" : conversion.status()) {
                case "PENDING" -> rawPending = rawPending.add(conversion.commissionAmount());
                case "APPROVED" -> rawApproved = rawApproved.add(conversion.commissionAmount());
                case "REJECTED" -> rawRejected = rawRejected.add(conversion.commissionAmount());
                case "REVERSED" -> rawReversed = rawReversed.add(conversion.commissionAmount());
                default -> {
                }
            }
        }
        BigDecimal totalRaw = rawPending.add(rawApproved).add(rawRejected).add(rawReversed);
        if (commissionCurrency == null || totalRaw.signum() == 0) {
            return new CommissionResult(pending, approved, rejected, reversed,
                    ZERO, ZERO, ZERO, ZERO, null);
        }
        if (commissionCurrency.equals(costCurrency)) {
            return new CommissionResult(pending, approved, rejected, reversed,
                    scale(rawPending), scale(rawApproved), scale(rawRejected), scale(rawReversed), null);
        }
        BigDecimal rate = fxIndex.rate(commissionCurrency, costCurrency, day);
        if (rate == null) {
            flags.add("MISSING_FX");
            return new CommissionResult(pending, approved, rejected, reversed,
                    ZERO, ZERO, ZERO, ZERO, null);
        }
        return new CommissionResult(pending, approved, rejected, reversed,
                convert(rawPending, rate), convert(rawApproved, rate),
                convert(rawRejected, rate), convert(rawReversed, rate), rate);
    }

    private static BigDecimal scale(BigDecimal value) {
        return value.setScale(MetricCalculator.SCALE, RoundingMode.HALF_UP);
    }

    private static BigDecimal convert(BigDecimal value, BigDecimal rate) {
        return value.multiply(rate).setScale(MetricCalculator.SCALE, RoundingMode.HALF_UP);
    }

    private static final class DailyBucket {
        long impressions;
        long clicks;
        BigDecimal costAmount = BigDecimal.ZERO;
        boolean hasCost;
        final Set<String> flags = new TreeSet<>();
    }

    private static final class CampaignBucket {
        long impressions;
        long clicks;
        BigDecimal costAmount = BigDecimal.ZERO;
        boolean hasCost;
        String campaignName;
        String offerName;
        String channelLabel;
        final List<ConversionFact> conversions = new ArrayList<>();
        final Set<String> flags = new TreeSet<>();
    }

    private static final class Unmatched {
        int count;
        BigDecimal commission = BigDecimal.ZERO;
    }

    private record CommissionResult(
            int pending,
            int approved,
            int rejected,
            int reversed,
            BigDecimal pendingAmount,
            BigDecimal approvedAmount,
            BigDecimal rejectedAmount,
            BigDecimal reversedAmount,
            BigDecimal fxRate
    ) {
    }

    private record CampKey(
            LocalDate day,
            String currency,
            UUID campaignId,
            UUID offerId,
            String channel,
            UUID contentAssetId
    ) {
        static final Comparator<CampKey> ORDER = Comparator.comparing(CampKey::day)
                .thenComparing(CampKey::currency)
                .thenComparing(CampKey::campaignId, Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(CampKey::offerId, Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(CampKey::channel, Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(CampKey::contentAssetId, Comparator.nullsFirst(Comparator.naturalOrder()));
    }

    private static final class MappingIndex {
        private final Map<String, List<MappingFact>> byAccountCampaign = new HashMap<>();

        MappingIndex(List<MappingFact> mappings) {
            for (MappingFact mapping : mappings) {
                byAccountCampaign
                        .computeIfAbsent(mapping.externalAccountId() + "|" + mapping.externalCampaignId(),
                                key -> new ArrayList<>())
                        .add(mapping);
            }
        }

        MappingFact resolve(String accountId, String campaignId, String adgroupId) {
            List<MappingFact> candidates = byAccountCampaign.get(accountId + "|" + campaignId);
            if (candidates == null) {
                return null;
            }
            if (adgroupId != null && !adgroupId.isEmpty()) {
                for (MappingFact mapping : candidates) {
                    if (!mapping.externalAdgroupId().isEmpty()
                            && mapping.externalAdgroupId().equals(adgroupId)) {
                        return mapping;
                    }
                }
            }
            for (MappingFact mapping : candidates) {
                if (mapping.externalAdgroupId().isEmpty()) {
                    return mapping;
                }
            }
            return null;
        }
    }

    private static final class FxIndex {
        private final Map<String, List<FxFact>> byPair = new HashMap<>();

        FxIndex(List<FxFact> rates) {
            for (FxFact rate : rates) {
                byPair.computeIfAbsent(rate.baseCurrency() + "->" + rate.quoteCurrency(),
                        key -> new ArrayList<>()).add(rate);
            }
        }

        BigDecimal rate(String base, String quote, LocalDate day) {
            List<FxFact> candidates = byPair.get(base + "->" + quote);
            if (candidates == null) {
                return null;
            }
            FxFact best = null;
            for (FxFact candidate : candidates) {
                if (candidate.effectiveFrom() == null || candidate.effectiveFrom().isAfter(day)) {
                    continue;
                }
                if (best == null
                        || candidate.effectiveFrom().isAfter(best.effectiveFrom())
                        || (candidate.effectiveFrom().equals(best.effectiveFrom())
                        && candidate.version() > best.version())) {
                    best = candidate;
                }
            }
            return best == null ? null : best.rate();
        }
    }
}
