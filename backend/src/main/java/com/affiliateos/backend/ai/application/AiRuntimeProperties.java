package com.affiliateos.backend.ai.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Java -> Python Agent runtime connection (4.8 §4.1 / §7.1). The HMAC secret
 * must be injected from the environment/config tree (e.g.
 * AFFILIATEOS_AI_HMAC_SECRET); it is never committed or printed.
 */
@ConfigurationProperties(prefix = "affiliateos.ai.runtime")
public class AiRuntimeProperties {

    private boolean enabled = false;
    private String baseUrl = "";
    /** Service id sent in X-AO-Service-Id (the Java side identity). */
    private String serviceId = "affiliateos-java";
    private String hmacSecret = "";
    private Duration connectTimeout = Duration.ofSeconds(5);
    private Duration readTimeout = Duration.ofSeconds(120);

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getServiceId() {
        return serviceId;
    }

    public void setServiceId(String serviceId) {
        this.serviceId = serviceId;
    }

    public String getHmacSecret() {
        return hmacSecret;
    }

    public void setHmacSecret(String hmacSecret) {
        this.hmacSecret = hmacSecret;
    }

    public Duration getConnectTimeout() {
        return connectTimeout;
    }

    public void setConnectTimeout(Duration connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public Duration getReadTimeout() {
        return readTimeout;
    }

    public void setReadTimeout(Duration readTimeout) {
        this.readTimeout = readTimeout;
    }
}
