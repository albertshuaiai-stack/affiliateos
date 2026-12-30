package com.affiliateos.backend.integration.application;

import org.springframework.stereotype.Component;

import java.time.ZoneId;
import java.time.DateTimeException;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Google Ads adapter skeleton (4.11 Phase 1, lead decision 2026-12-30).
 *
 * <p>Phase 1 scope: provider catalog entry + connection management + encrypted
 * credential storage + {@code testConnection} that validates the stored
 * configuration/credential locally and performs <b>zero real outbound
 * calls</b>. OAuth authorization-code flow and real Google Ads pull sync are
 * NOT enabled in Phase 1 (Google Ads data in Phase A flows through the 4.4
 * ads_front push token); {@link #sync} therefore reports UNSUPPORTED.
 * {@link #allowedHosts()} is declared for the future pull implementation so
 * the shared HTTP client policy is ready.</p>
 */
@Component
public class GoogleAdsIntegrationAdapter implements IntegrationAdapter {

    public static final String PROVIDER_CODE = "google_ads";
    public static final String CREDENTIAL_KIND_OAUTH_TOKEN = "OAUTH_TOKEN";

    private static final Pattern CUSTOMER_ID_PATTERN = Pattern.compile("^\\d{6,20}$");
    private static final Pattern CURRENCY_PATTERN = Pattern.compile("^[A-Z]{3}$");
    private static final Set<String> CONFIG_KEYS =
            Set.of("customerId", "timezone", "currency");
    private static final Set<String> CREDENTIAL_KINDS =
            Set.of(CREDENTIAL_KIND_OAUTH_TOKEN);
    private static final Set<String> PAYLOAD_KEYS =
            Set.of("accessToken", "refreshToken", "tokenType");
    private static final Set<String> ALLOWED_HOSTS =
            Set.of("googleads.googleapis.com", "*.googleapis.com");
    private static final int MAX_VALUE_LENGTH = 4096;

    @Override
    public String providerCode() {
        return PROVIDER_CODE;
    }

    @Override
    public Set<String> allowedHosts() {
        return ALLOWED_HOSTS;
    }

    @Override
    public Set<String> credentialKinds() {
        return CREDENTIAL_KINDS;
    }

    @Override
    public void validateConfig(Map<String, Object> config) {
        Map<String, Object> values = config == null ? Map.of() : config;
        for (String key : values.keySet()) {
            if (!CONFIG_KEYS.contains(key)) {
                throw new InvalidIntegrationRequestException("Unsupported connection config key: " + key);
            }
        }
        Object customerId = values.get("customerId");
        if (!(customerId instanceof String customerIdValue)
                || !CUSTOMER_ID_PATTERN.matcher(customerIdValue).matches()) {
            throw new InvalidIntegrationRequestException(
                    "config.customerId must be 6-20 digits for google_ads"
            );
        }
        Object timezone = values.get("timezone");
        if (timezone != null) {
            if (!(timezone instanceof String timezoneValue) || timezoneValue.isBlank()) {
                throw new InvalidIntegrationRequestException("config.timezone must be a timezone id");
            }
            try {
                ZoneId.of(timezoneValue);
            } catch (DateTimeException exception) {
                throw new InvalidIntegrationRequestException("config.timezone must be a valid timezone id");
            }
        }
        Object currency = values.get("currency");
        if (currency != null) {
            if (!(currency instanceof String currencyValue)
                    || !CURRENCY_PATTERN.matcher(currencyValue).matches()) {
                throw new InvalidIntegrationRequestException("config.currency must be a 3-letter uppercase code");
            }
        }
    }

    @Override
    public void validateCredentialPayload(
            String credentialKind,
            Map<String, Object> payload
    ) {
        if (!CREDENTIAL_KIND_OAUTH_TOKEN.equals(credentialKind)) {
            throw new InvalidCredentialPayloadException(
                    "Unsupported credential kind for google_ads"
            );
        }
        Map<String, Object> values = payload == null ? Map.of() : payload;
        for (String key : values.keySet()) {
            if (!PAYLOAD_KEYS.contains(key)) {
                throw new InvalidCredentialPayloadException("Unsupported credential payload field");
            }
        }
        Object accessToken = values.get("accessToken");
        if (!(accessToken instanceof String token)
                || token.isBlank()
                || token.length() > MAX_VALUE_LENGTH) {
            throw new InvalidCredentialPayloadException("accessToken is required");
        }
        Object refreshToken = values.get("refreshToken");
        if (refreshToken != null) {
            if (!(refreshToken instanceof String refresh)
                    || refresh.isBlank()
                    || refresh.length() > MAX_VALUE_LENGTH) {
                throw new InvalidCredentialPayloadException("refreshToken is invalid");
            }
        }
        Object tokenType = values.get("tokenType");
        if (tokenType != null) {
            if (!(tokenType instanceof String type)
                    || type.isBlank()
                    || type.length() > 40) {
                throw new InvalidCredentialPayloadException("tokenType is invalid");
            }
        }
    }

    @Override
    public ConnectionTestResult testConnection(IntegrationContext context) {
        // Phase 1: local validation only; zero real outbound calls.
        try {
            validateConfig(context.config());
            Map<String, Object> payload = context.credentials()
                    .get(CREDENTIAL_KIND_OAUTH_TOKEN);
            if (payload == null) {
                return ConnectionTestResult.failure("CREDENTIAL_NOT_CONFIGURED");
            }
            validateCredentialPayload(CREDENTIAL_KIND_OAUTH_TOKEN, payload);
            return ConnectionTestResult.success(0L);
        } catch (InvalidIntegrationRequestException exception) {
            return ConnectionTestResult.failure("INVALID_CONFIG");
        } catch (InvalidCredentialPayloadException exception) {
            return ConnectionTestResult.failure("AUTH_FAILED");
        }
    }

    @Override
    public SyncResult sync(
            IntegrationContext context,
            IntegrationSyncRequest request
    ) {
        // Real Google Ads pull is not enabled in Phase 1 (4.11 design X-17 / lead decision).
        return SyncResult.failed(
                "UNSUPPORTED",
                "Google Ads pull sync is not enabled in Phase 1"
        );
    }
}
