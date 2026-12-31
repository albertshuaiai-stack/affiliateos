package com.affiliateos.backend.analytics.application;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Enables the Spring scheduler for the Phase A built-in analytics export
 * worker (4.10.6). The refresh scheduler/worker lands in 4.10.7.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class AnalyticsSchedulerConfiguration {
}
