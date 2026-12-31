package com.affiliateos.backend.ai.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * 4.8.4 machine interface (Python -> Java) settings. Off by default: the
 * /internal/v1/** surface only exists when affiliateos.ai.internal.enabled=true
 * and a shared HMAC secret (>= 16 chars) is configured from the environment.
 * The secret is never committed, logged or echoed.
 */
@ConfigurationProperties(prefix = "affiliateos.ai.internal")
public class AiInternalProperties {

    private boolean enabled = false;
    private String hmacSecret = "";
    /** Service identities allowed to call the internal API (Python runtime). */
    private List<String> allowedServiceIds = new ArrayList<>(List.of("affiliateos-python"));
    private Duration timestampWindow = Duration.ofSeconds(300);
    private Duration nonceTtl = Duration.ofMinutes(10);
    /** Request body limit; larger payloads are rejected with 413. */
    private long maxBodyBytes = 1024L * 1024L;
    /** Run tool-call approval lifetime (design Q5 default 24h). */
    private Duration approvalTtl = Duration.ofHours(24);

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getHmacSecret() {
        return hmacSecret;
    }

    public void setHmacSecret(String hmacSecret) {
        this.hmacSecret = hmacSecret;
    }

    public List<String> getAllowedServiceIds() {
        return allowedServiceIds;
    }

    public void setAllowedServiceIds(List<String> allowedServiceIds) {
        this.allowedServiceIds = allowedServiceIds == null ? new ArrayList<>() : new ArrayList<>(allowedServiceIds);
    }

    public Duration getTimestampWindow() {
        return timestampWindow;
    }

    public void setTimestampWindow(Duration timestampWindow) {
        this.timestampWindow = timestampWindow;
    }

    public Duration getNonceTtl() {
        return nonceTtl;
    }

    public void setNonceTtl(Duration nonceTtl) {
        this.nonceTtl = nonceTtl;
    }

    public long getMaxBodyBytes() {
        return maxBodyBytes;
    }

    public void setMaxBodyBytes(long maxBodyBytes) {
        this.maxBodyBytes = maxBodyBytes;
    }

    public Duration getApprovalTtl() {
        return approvalTtl;
    }

    public void setApprovalTtl(Duration approvalTtl) {
        this.approvalTtl = approvalTtl;
    }
}
