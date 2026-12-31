package com.affiliateos.backend.ai.application;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Duration;

/**
 * Enables the 4.8.3 scheduled worker only when affiliateos.ai.worker.enabled=true.
 *
 * Fail-fast invariants (P1-1):
 *  - the worker needs the HTTP runtime client (runtime.enabled=true);
 *  - the outbox lease must be >= the runtime read timeout + a 30s safety margin,
 *    because a claimed event is finalized only after the synchronous runtime
 *    call returns; a shorter lease would let a second worker re-claim and
 *    dispatch the same task twice.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "affiliateos.ai.worker", name = "enabled", havingValue = "true")
@EnableScheduling
public class AiWorkerSchedulerConfiguration {

    private static final Duration LEASE_SAFETY_MARGIN = Duration.ofSeconds(30);

    @Bean
    public AiWorkerScheduler aiWorkerScheduler(
            AiWorkerService workerService,
            AgentRuntimeClient runtimeClient,
            AiWorkerProperties workerProperties,
            AiRuntimeProperties runtimeProperties
    ) {
        if (!(runtimeClient instanceof HttpAgentRuntimeClient)) {
            throw new IllegalStateException(
                    "affiliateos.ai.worker.enabled=true requires affiliateos.ai.runtime.enabled=true");
        }
        Duration readTimeout = runtimeProperties.getReadTimeout() == null
                ? Duration.ofSeconds(120) : runtimeProperties.getReadTimeout();
        Duration requiredLease = readTimeout.plus(LEASE_SAFETY_MARGIN);
        if (workerProperties.getLease() == null || workerProperties.getLease().compareTo(requiredLease) < 0) {
            throw new IllegalStateException(
                    "affiliateos.ai.worker.lease (" + workerProperties.getLease()
                            + ") must be >= affiliateos.ai.runtime.read-timeout + 30s (" + requiredLease + ")");
        }
        return new AiWorkerScheduler(workerService);
    }
}
