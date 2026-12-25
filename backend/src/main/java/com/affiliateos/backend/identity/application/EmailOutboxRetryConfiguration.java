package com.affiliateos.backend.identity.application;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(EmailOutboxRetryProperties.class)
public class EmailOutboxRetryConfiguration {

    @Bean
    public EmailOutboxRetryPolicy emailOutboxRetryPolicy(
            EmailOutboxRetryProperties properties
    ) {
        return new EmailOutboxRetryPolicy(properties);
    }
}
