package com.affiliateos.backend.ai.application;

import com.affiliateos.backend.ai.infrastructure.AgentApprovalRepository;
import com.affiliateos.backend.ai.infrastructure.AgentRunRepository;
import com.affiliateos.backend.ai.infrastructure.AgentRunStepRepository;
import com.affiliateos.backend.ai.infrastructure.AgentTaskOutboxRepository;
import com.affiliateos.backend.ai.infrastructure.AiDecisionRepository;
import com.affiliateos.backend.ai.infrastructure.ModelUsageRecordRepository;
import com.affiliateos.backend.audit.application.AuditLogService;

import io.micrometer.core.instrument.MeterRegistry;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;

/**
 * PB-3 AI maintenance wiring: Micrometer metrics (existing registry), DB
 * backlog collector and the retention scheduler. Metrics/schedulers are always
 * registered; the retention job itself is off by default
 * (affiliateos.ai.retention.enabled=false) and dry-run by default.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableConfigurationProperties(AiRetentionProperties.class)
public class AiMaintenanceConfiguration {

    @Bean
    public AiMetrics aiMetrics(MeterRegistry meterRegistry) {
        return new AiMetrics(meterRegistry);
    }

    @Bean
    public AiMetricsCollector aiMetricsCollector(
            AgentTaskOutboxRepository outboxRepository,
            AgentRunRepository runRepository,
            AgentApprovalRepository approvalRepository,
            Clock clock,
            AiMetrics metrics
    ) {
        return new AiMetricsCollector(outboxRepository, runRepository, approvalRepository, clock, metrics);
    }

    @Bean
    public AiRetentionService aiRetentionService(
            AiRetentionProperties properties,
            PlatformTransactionManager transactionManager,
            ModelUsageRecordRepository usageRepository,
            AgentRunStepRepository stepRepository,
            AgentTaskOutboxRepository outboxRepository,
            AgentRunRepository runRepository,
            AiDecisionRepository decisionRepository,
            AuditLogService auditLogService,
            Clock clock,
            AiMetrics metrics
    ) {
        return new AiRetentionService(
                properties, transactionManager, usageRepository, stepRepository, outboxRepository,
                runRepository, decisionRepository, auditLogService, clock, metrics);
    }

    @Bean
    public AiRetentionScheduler aiRetentionScheduler(
            AiRetentionProperties properties, AiRetentionService retentionService) {
        return new AiRetentionScheduler(properties, retentionService);
    }
}
