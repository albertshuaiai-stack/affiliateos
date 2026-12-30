package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.application.runtime.WorkerRuntime;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AutomationWorkerProperties.class)
public class AutomationWorkerConfiguration {

    @Bean
    public WorkerRuntime outboxWorkerRuntime(
            OutboxQueueAdapter adapter,
            OutboxWorkProcessor processor,
            AutomationWorkerProperties properties,
            Clock clock
    ) {
        return new WorkerRuntime(properties.getWorkerId() + "-outbox", adapter, processor, properties, clock);
    }

    @Bean
    public WorkerRuntime taskWorkerRuntime(
            TaskQueueAdapter adapter,
            TaskWorkProcessor processor,
            AutomationWorkerProperties properties,
            Clock clock
    ) {
        return new WorkerRuntime(properties.getWorkerId() + "-tasks", adapter, processor, properties, clock);
    }
}
