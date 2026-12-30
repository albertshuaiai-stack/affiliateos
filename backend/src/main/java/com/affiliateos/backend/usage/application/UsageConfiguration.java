package com.affiliateos.backend.usage.application;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(UsageQuotaProperties.class)
public class UsageConfiguration {
}
