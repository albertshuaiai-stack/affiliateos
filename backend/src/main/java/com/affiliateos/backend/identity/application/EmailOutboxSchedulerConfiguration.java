package com.affiliateos.backend.identity.application;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(
        prefix = "affiliateos.identity.email-outbox.scheduler",
        name = "enabled",
        havingValue = "true"
)
@EnableScheduling
@EnableConfigurationProperties(EmailOutboxSchedulerProperties.class)
public class EmailOutboxSchedulerConfiguration {

    @Bean
    public EmailOutboxScheduler emailOutboxScheduler(
            EmailOutboxDispatcher dispatcher
    ) {
        return new EmailOutboxScheduler(dispatcher);
    }
}
