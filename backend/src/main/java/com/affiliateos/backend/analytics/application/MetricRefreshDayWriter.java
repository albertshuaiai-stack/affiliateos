package com.affiliateos.backend.analytics.application;

import com.affiliateos.backend.analytics.infrastructure.CampaignMetricRepository;
import com.affiliateos.backend.analytics.infrastructure.DailyMetricRepository;
import com.affiliateos.backend.analytics.infrastructure.TrackingFactsQuery;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Writes one metric day in its own transaction: read 4.6 facts for the day,
 * aggregate, delete the window rows for that day (so vanished dimension
 * combinations do not linger) and insert the recomputed rows. Re-running the
 * same day yields the same rows (idempotent recompute, 4.10 §4.3/§7).
 */
@Service
public class MetricRefreshDayWriter {

    private final TrackingFactsQuery factsQuery;
    private final DailyMetricRepository dailyMetricRepository;
    private final CampaignMetricRepository campaignMetricRepository;

    public MetricRefreshDayWriter(
            TrackingFactsQuery factsQuery,
            DailyMetricRepository dailyMetricRepository,
            CampaignMetricRepository campaignMetricRepository
    ) {
        this.factsQuery = factsQuery;
        this.dailyMetricRepository = dailyMetricRepository;
        this.campaignMetricRepository = campaignMetricRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public long writeDay(UUID workspaceId, LocalDate day, UUID runId, String formulaVersion) {
        Instant asOf = Instant.now();
        TrackingFacts facts = factsQuery.load(workspaceId, day, day, asOf);
        MetricAggregator.Result result =
                MetricAggregator.aggregate(workspaceId, day, day, facts, runId, formulaVersion, asOf);

        dailyMetricRepository.deleteForDay(workspaceId, day);
        campaignMetricRepository.deleteForDay(workspaceId, day);
        dailyMetricRepository.saveAll(result.dailyMetrics());
        campaignMetricRepository.saveAll(result.campaignMetrics());
        return result.dailyMetrics().size() + result.campaignMetrics().size();
    }
}
