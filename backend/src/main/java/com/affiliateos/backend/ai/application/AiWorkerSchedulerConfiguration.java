package com.affiliateos.backend.ai.application;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Enables the 4.8.3 scheduled worker only when affiliateos.ai.worker.enabled=true.
 * Fails fast if the worker is enabled without the HTTP runtime client, so a
 * misconfigured deployment never silently turns dispatch into DEAD events.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "affiliateos.ai.worker", name = "enabled", havingValue = "true")
@EnableScheduling
public class AiWorkerSchedulerConfiguration {

    @Bean
    public AiWorkerScheduler aiWorkerScheduler(
            AiWorkerService workerService, AgentRuntimeClient runtimeClient) {
        if (!(runtimeClient instanceof HttpAgentRuntimeClient)) {
            throw new IllegalStateException(
                    "affiliateos.ai.worker.enabled=true requires affiliateos.ai.runtime.enabled=true");
        }
        return new AiWorkerScheduler(workerService);
    }
}
