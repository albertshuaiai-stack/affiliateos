package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.application.CommissionFacts.Fact;
import com.affiliateos.backend.analytics.domain.RevenueMetric;
import com.affiliateos.backend.analytics.infrastructure.CampaignMetricRepository;
import com.affiliateos.backend.analytics.infrastructure.CommissionFactsQuery;
import com.affiliateos.backend.analytics.infrastructure.DailyMetricRepository;
import com.affiliateos.backend.analytics.infrastructure.RevenueMetricRepository;
import com.affiliateos.backend.analytics.infrastructure.TrackingFactsQuery;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Writes one metric day in its own transaction: read 4.6 tracking facts and
 * 4.7 commission facts (view commission_facts) for the day, aggregate, delete
 * the window rows for that day (so vanished dimension combinations do not
 * linger) and insert the recomputed rows (daily_metrics, campaign_metrics,
 * revenue_metrics; 4.10.3 adds revenue). Re-running the same day yields the
 * same rows (idempotent recompute, 4.10 §4.3/§7).
 */
@Service
public class MetricRefreshDayWriter {

    private final TrackingFactsQuery factsQuery;
    private final CommissionFactsQuery commissionFactsQuery;
    private final DailyMetricRepository dailyMetricRepository;
    private final CampaignMetricRepository campaignMetricRepository;
    private final RevenueMetricRepository revenueMetricRepository;

    public MetricRefreshDayWriter(
            TrackingFactsQuery factsQuery,
            CommissionFactsQuery commissionFactsQuery,
            DailyMetricRepository dailyMetricRepository,
            CampaignMetricRepository campaignMetricRepository,
            RevenueMetricRepository revenueMetricRepository
    ) {
        this.factsQuery = factsQuery;
        this.commissionFactsQuery = commissionFactsQuery;
        this.dailyMetricRepository = dailyMetricRepository;
        this.campaignMetricRepository = campaignMetricRepository;
        this.revenueMetricRepository = revenueMetricRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public long writeDay(UUID workspaceId, LocalDate day, UUID runId, String formulaVersion) {
        Instant asOf = Instant.now();
        TrackingFacts facts = factsQuery.load(workspaceId, day, day, asOf);
        MetricAggregator.Result result =
                MetricAggregator.aggregate(workspaceId, day, day, facts, runId, formulaVersion, asOf);
        List<Fact> commissionFacts = commissionFactsQuery.load(workspaceId, day, day);
        List<RevenueMetric> revenueMetrics = RevenueAggregator.aggregate(
                workspaceId, day, commissionFacts, runId, formulaVersion, asOf);

        dailyMetricRepository.deleteForDay(workspaceId, day);
        campaignMetricRepository.deleteForDay(workspaceId, day);
        revenueMetricRepository.deleteForDay(workspaceId, day);
        dailyMetricRepository.saveAll(result.dailyMetrics());
        campaignMetricRepository.saveAll(result.campaignMetrics());
        revenueMetricRepository.saveAll(revenueMetrics);
        return result.dailyMetrics().size() + result.campaignMetrics().size() + revenueMetrics.size();
    }
}
