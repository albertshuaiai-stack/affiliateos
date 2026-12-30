package com.affiliateos.backend.usage.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Optional per-metric quota configured by ops ({@code affiliateos.usage.quotas.<METRIC>=<limit>}).
 * Complete plan limits are DEFERRED (P2-01); when no quota is configured for
 * a metric no quota alert is produced. Phase A quota alerts are soft (warnings
 * only - usage is never rejected).
 */
@ConfigurationProperties(prefix = "affiliateos.usage")
public class UsageQuotaProperties {

    private Map<String, BigDecimal> quotas = new LinkedHashMap<>();

    public Map<String, BigDecimal> getQuotas() {
        return quotas;
    }

    public void setQuotas(Map<String, BigDecimal> quotas) {
        this.quotas = quotas == null ? new LinkedHashMap<>() : quotas;
    }
}
