package com.affiliateos.backend.identity.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Objects;

@ConfigurationProperties(prefix = "affiliateos.identity.email-provider")
public class EmailProviderProperties {

    private Type type = Type.MOCK;

    private final Resend resend = new Resend();

    public Type getType() {
        return type;
    }

    public void setType(Type type) {
        if (type == null) {
            throw new IllegalArgumentException(
                    "Email provider type cannot be null"
            );
        }

        this.type = type;
    }

    public Resend getResend() {
        return resend;
    }

    public enum Type {
        MOCK,
        RESEND
    }

    public static class Resend {

        private boolean enabled;

        private String apiKey = "";

        private String from = "";

        private Duration connectTimeout = Duration.ofSeconds(3);

        private Duration requestTimeout = Duration.ofSeconds(10);

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = Objects.requireNonNull(
                    apiKey,
                    "Resend API key cannot be null"
            );
        }

        public String getFrom() {
            return from;
        }

        public void setFrom(String from) {
            this.from = Objects.requireNonNull(
                    from,
                    "Resend sender address cannot be null"
            );
        }

        public Duration getConnectTimeout() {
            return connectTimeout;
        }

        public void setConnectTimeout(Duration connectTimeout) {
            requirePositiveDuration(
                    connectTimeout,
                    "Resend connection timeout"
            );

            this.connectTimeout = connectTimeout;
        }

        public Duration getRequestTimeout() {
            return requestTimeout;
        }

        public void setRequestTimeout(Duration requestTimeout) {
            requirePositiveDuration(
                    requestTimeout,
                    "Resend request timeout"
            );

            this.requestTimeout = requestTimeout;
        }

        private static void requirePositiveDuration(
                Duration duration,
                String description
        ) {
            Objects.requireNonNull(
                    duration,
                    description + " cannot be null"
            );

            if (duration.isZero() || duration.isNegative()) {
                throw new IllegalArgumentException(
                        description + " must be positive"
                );
            }
        }
    }
}
