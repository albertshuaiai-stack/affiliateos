package com.affiliateos.backend.analytics.infrastructure;

import com.affiliateos.backend.analytics.domain.AnomalyStatus;
import com.affiliateos.backend.analytics.domain.MetricAnomaly;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface MetricAnomalyRepository
        extends JpaRepository<MetricAnomaly, UUID>, JpaSpecificationExecutor<MetricAnomaly> {

    Optional<MetricAnomaly> findByIdAndWorkspaceId(UUID id, UUID workspaceId);

    Optional<MetricAnomaly> findFirstByWorkspaceIdAndRuleCodeAndMetricCodeAndMetricDateAndScopeKeyAndStatusIn(
            UUID workspaceId,
            String ruleCode,
            String metricCode,
            LocalDate metricDate,
            String scopeKey,
            Collection<AnomalyStatus> statuses);
}
