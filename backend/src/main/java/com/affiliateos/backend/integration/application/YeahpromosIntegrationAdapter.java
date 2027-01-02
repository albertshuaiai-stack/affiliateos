package com.affiliateos.backend.integration.application;

import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Yeahpromos adapter skeleton for B0 (docs: 2027-01-02_B0_Adapter设计细化_v1 §8.3).
 *
 * <p><b>Skeleton scope only.</b> The B0 implementation batch registers this class as a Spring bean
 * ({@code @Component}) together with the {@code integration_providers} seed for {@code yeahpromos}; the
 * skeleton deliberately stays a plain class so the existing 4.11 Phase A adapter registry and tests are
 * unchanged and nothing becomes connectable before the migration number is approved by lead.</p>
 *
 * <p>Implemented here: provider metadata, config/credential schema validation, local-only
 * {@code testConnection} (no outbound), and a {@code sync} stub. The B0 batch adds the outbound pull over
 * the shared HTTP policy ({@link com.affiliateos.backend.integration.support.IntegrationHttpPolicy})
 * (Monetization {@code GET /index/getadvert/getadvert} and Transaction
 * {@code GET /index/Getorder/getorder}; header {@code token}; query {@code site_id}; 10 requests/minute,
 * limit 1000/page, 4h postback cadence), and the write path through the 4.3 (offer/rule upsert) and
 * 4.6 (conversion ingestion) public application services — never other modules' repositories.</p>
 *
 * <p>No credential value is ever logged, returned or embedded in an exception message.</p>
 */
public class YeahpromosIntegrationAdapter implements IntegrationAdapter {

    public static final String PROVIDER_CODE = YeahpromosFieldMapping.PROVIDER_CODE;
    public static final String CREDENTIAL_KIND_WEBSITE_TOKEN = YeahpromosFieldMapping.CREDENTIAL_KIND_WEBSITE_TOKEN;

    private static final Set<String> CONFIG_KEYS = Set.of("siteId", "defaultCurrency");
    private static final Set<String> PAYLOAD_KEYS = Set.of("token");
    private static final Set<String> CREDENTIAL_KINDS = Set.of(CREDENTIAL_KIND_WEBSITE_TOKEN);
    private static final Set<String> ALLOWED_HOSTS = Set.of(YeahpromosFieldMapping.ALLOWED_HOST);
    private static final Pattern SITE_ID_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");
    private static final Pattern CURRENCY_PATTERN = Pattern.compile("^[A-Z]{3}$");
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
    public Set<String> requiredCredentialKinds() {
        return CREDENTIAL_KINDS;
    }

    /**
     * Non-secret connection config: {@code siteId} (YP website id, required) and {@code defaultCurrency}
     * (optional ISO-4217; defaults to USD for YP). Unknown keys are rejected (400 VALIDATION_FAILED).
     */
    @Override
    public void validateConfig(Map<String, Object> config) {
        Map<String, Object> values = config == null ? Map.of() : config;
        for (String key : values.keySet()) {
            if (!CONFIG_KEYS.contains(key)) {
                throw new InvalidIntegrationRequestException(
                        "Unsupported connection config key for yeahpromos: " + key);
            }
        }
        Object siteId = values.get("siteId");
        if (!(siteId instanceof String site) || !SITE_ID_PATTERN.matcher(site).matches()) {
            throw new InvalidIntegrationRequestException(
                    "config.siteId is required for yeahpromos (1-64 alphanumeric characters).");
        }
        Object defaultCurrency = values.get("defaultCurrency");
        if (defaultCurrency != null) {
            if (!(defaultCurrency instanceof String currency) || !CURRENCY_PATTERN.matcher(currency).matches()) {
                throw new InvalidIntegrationRequestException(
                        "config.defaultCurrency must be an ISO-4217 code.");
            }
        }
    }

    /**
     * Credential payload for the YP website token: {@code {token}} only. Messages never repeat the value.
     */
    @Override
    public void validateCredentialPayload(String credentialKind, Map<String, Object> payload) {
        if (!CREDENTIAL_KINDS.contains(credentialKind)) {
            throw new InvalidCredentialPayloadException(
                    "Unsupported credential kind for yeahpromos.");
        }
        Map<String, Object> values = payload == null ? Map.of() : payload;
        for (String key : values.keySet()) {
            if (!PAYLOAD_KEYS.contains(key)) {
                throw new InvalidCredentialPayloadException(
                        "Unsupported credential payload key for yeahpromos.");
            }
        }
        Object token = values.get("token");
        if (!(token instanceof String text) || text.isBlank() || text.length() > MAX_VALUE_LENGTH) {
            throw new InvalidCredentialPayloadException(
                    "credential token is required for yeahpromos.");
        }
    }

    /**
     * Skeleton: local validation only (zero outbound calls). The B0 batch adds a minimal
     * {@code getadvert} probe ({@code page=1, limit=1}) through the shared HTTP client and maps provider
     * failures to the 4.11 taxonomy (AUTH_FAILED / FORBIDDEN / RATE_LIMITED / UPSTREAM_5XX / TIMEOUT) without
     * returning raw provider responses.
     */
    @Override
    public ConnectionTestResult testConnection(IntegrationContext context) {
        if (context == null) {
            return ConnectionTestResult.failure("INVALID_CONFIG");
        }
        try {
            validateConfig(context.config());
            validateCredentialPayload(CREDENTIAL_KIND_WEBSITE_TOKEN,
                    context.credentials().get(CREDENTIAL_KIND_WEBSITE_TOKEN));
            return ConnectionTestResult.success(0L);
        } catch (InvalidIntegrationRequestException | InvalidCredentialPayloadException exception) {
            return ConnectionTestResult.failure("INVALID_CONFIG");
        }
    }

    /**
     * Skeleton stub. B0 batch: no window -> offers pull ({@code getadvert}: site_id, elite=0, page, limit=1000;
     * cursor = page); windowStart/windowEnd -> transactions pull ({@code getorder}: site_id, startDate,
     * endDate, is_amazon=0, page, limit=1000); rows map through {@link YeahpromosFieldMapping}; writes go
     * through the 4.3 offer/rule service and the 4.6 conversion ingestion port; outbound is rate limited to
     * 10 requests/minute with a single in-flight request and backoff on 429 / Retry-After.
     */
    @Override
    public SyncResult sync(IntegrationContext context, IntegrationSyncRequest request) {
        return SyncResult.failed("UNSUPPORTED",
                "Yeahpromos pull sync is not implemented in the B0 adapter skeleton "
                        + "(offers getadvert / transactions getorder).");
    }
}
