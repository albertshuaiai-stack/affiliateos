package com.affiliateos.backend.identity.application;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Objects;

@Component
@ConfigurationProperties(prefix = "affiliateos.identity.email-verification")
public class EmailVerificationProperties {

    private Duration tokenTtl = Duration.ofHours(24);

    private String verificationPageUrl = "";

    public Duration getTokenTtl() {
        return tokenTtl;
    }

    public String getVerificationPageUrl() {
        return verificationPageUrl;
    }

    public void setVerificationPageUrl(String verificationPageUrl) {
        this.verificationPageUrl = Objects.requireNonNull(
                verificationPageUrl,
                "Email verification page URL cannot be null"
        );
    }

    public void setTokenTtl(Duration tokenTtl) {

        Objects.requireNonNull(
                tokenTtl,
                "Email verification token TTL cannot be null"
        );

        if (tokenTtl.isZero() || tokenTtl.isNegative()) {
            throw new IllegalArgumentException(
                    "Email verification token TTL must be positive"
            );
        }

        this.tokenTtl = tokenTtl;
    }
}
