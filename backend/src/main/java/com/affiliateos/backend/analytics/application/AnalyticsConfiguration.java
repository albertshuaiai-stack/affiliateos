package com.affiliateos.backend.analytics.application;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({
        AnalyticsProperties.class,
        AnalyticsExportProperties.class,
        AnalyticsRefreshScheduleProperties.class
})
public class AnalyticsConfiguration {
}
