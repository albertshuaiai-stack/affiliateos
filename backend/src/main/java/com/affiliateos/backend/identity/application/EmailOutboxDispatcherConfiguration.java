package com.affiliateos.backend.identity.application;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(EmailOutboxDispatcherProperties.class)
public class EmailOutboxDispatcherConfiguration {

    @Bean
    public Clock emailOutboxClock() {
        return Clock.systemUTC();
    }
}
