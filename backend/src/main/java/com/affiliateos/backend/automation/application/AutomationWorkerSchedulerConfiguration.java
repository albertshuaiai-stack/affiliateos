package com.affiliateos.backend.automation.application;

import com.affiliateos.backend.automation.application.runtime.WorkerRuntime;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(
        prefix = "affiliateos.automation.worker",
        name = "enabled",
        havingValue = "true"
)
@EnableScheduling
public class AutomationWorkerSchedulerConfiguration {

    @Bean
    public AutomationWorkerScheduler automationWorkerScheduler(
            ScheduledJobMaterializer materializer,
            @Qualifier("taskWorkerRuntime") WorkerRuntime taskWorkerRuntime,
            @Qualifier("outboxWorkerRuntime") WorkerRuntime outboxWorkerRuntime
    ) {
        return new AutomationWorkerScheduler(materializer, taskWorkerRuntime, outboxWorkerRuntime);
    }
}
