package com.affiliateos.backend.ai.application;

import com.affiliateos.backend.ai.infrastructure.AgentApprovalRepository;
import com.affiliateos.backend.ai.infrastructure.AgentRunRepository;
import com.affiliateos.backend.ai.infrastructure.AgentTaskOutboxRepository;
import com.affiliateos.backend.ai.infrastructure.AgentTaskRepository;
import com.affiliateos.backend.ai.infrastructure.AgentToolRepository;
import com.affiliateos.backend.ai.infrastructure.AgentVersionRepository;
import com.affiliateos.backend.ai.infrastructure.AgentVersionToolRepository;
import com.affiliateos.backend.ai.infrastructure.AiDecisionRepository;
import com.affiliateos.backend.ai.infrastructure.PromptVersionRepository;
import com.affiliateos.backend.audit.application.AuditLogService;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.UUID;

/**
 * 4.8.3 worker wiring. Worker is off by default; the HTTP runtime client is
 * only created when affiliateos.ai.runtime.enabled=true (HMAC secret from env,
 * never committed). With the runtime disabled a fail-closed stub rejects calls.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({AiWorkerProperties.class, AiRuntimeProperties.class})
public class AiWorkerConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "affiliateos.ai.runtime", name = "enabled", havingValue = "true")
    public AgentRuntimeClient httpAgentRuntimeClient(
            AiRuntimeProperties properties, JsonMapper jsonMapper, Clock clock) {
        return new HttpAgentRuntimeClient(properties, jsonMapper, clock);
    }

    @Bean
    @ConditionalOnProperty(prefix = "affiliateos.ai.runtime", name = "enabled", havingValue = "false", matchIfMissing = true)
    public AgentRuntimeClient disabledAgentRuntimeClient() {
        return new AgentRuntimeClient() {
            @Override
            public void startRun(RunStartCommand command) {
                throw notConfigured();
            }

            @Override
            public void cancelRun(UUID runId) {
                throw notConfigured();
            }

            @Override
            public void pauseRun(UUID runId) {
                throw notConfigured();
            }

            @Override
            public void resumeRun(UUID runId) {
                throw notConfigured();
            }

            private AgentRuntimeUnavailableException notConfigured() {
                return new AgentRuntimeUnavailableException(
                        "AGENT_RUNTIME_NOT_CONFIGURED", "affiliateos.ai.runtime.enabled is false");
            }
        };
    }

    @Bean
    public AiWorkerService aiWorkerService(
            AiWorkerProperties properties,
            AgentRuntimeClient runtimeClient,
            PlatformTransactionManager transactionManager,
            Clock clock,
            AgentTaskRepository taskRepository,
            AgentRunRepository runRepository,
            AgentVersionRepository agentVersionRepository,
            PromptVersionRepository promptVersionRepository,
            AgentVersionToolRepository agentVersionToolRepository,
            AgentToolRepository agentToolRepository,
            AgentTaskOutboxRepository outboxRepository,
            AgentApprovalRepository approvalRepository,
            AiDecisionRepository decisionRepository,
            AuditLogService auditLogService,
            AiMetrics metrics
    ) {
        return new AiWorkerService(
                properties, runtimeClient, transactionManager, clock, taskRepository, runRepository,
                agentVersionRepository, promptVersionRepository, agentVersionToolRepository, agentToolRepository,
                outboxRepository, approvalRepository, decisionRepository, auditLogService, metrics);
    }
}
