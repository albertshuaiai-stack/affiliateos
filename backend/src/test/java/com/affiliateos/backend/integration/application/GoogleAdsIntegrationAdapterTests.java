package com.affiliateos.backend.integration.application;

import com.affiliateos.backend.integration.domain.SyncRunStatus;
import com.affiliateos.backend.integration.support.IntegrationHttpPolicy;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GoogleAdsIntegrationAdapterTests {

    private final GoogleAdsIntegrationAdapter adapter =
            new GoogleAdsIntegrationAdapter();

    @Test
    void shouldDeclareProviderCodeAndAllowlist() {
        assertEquals("google_ads", adapter.providerCode());
        assertTrue(adapter.allowedHosts().contains("googleads.googleapis.com"));
        assertEquals(Set.of("OAUTH_TOKEN"), adapter.credentialKinds());
        assertEquals(Set.of("OAUTH_TOKEN"), adapter.requiredCredentialKinds());
    }

    @Test
    void shouldValidateConfigSchema() {
        adapter.validateConfig(Map.of(
                "customerId", "1234567890",
                "timezone", "UTC",
                "currency", "USD"
        ));
        adapter.validateConfig(Map.of("customerId", "123456"));

        assertThrows(InvalidIntegrationRequestException.class,
                () -> adapter.validateConfig(Map.of()));
        assertThrows(InvalidIntegrationRequestException.class,
                () -> adapter.validateConfig(Map.of("customerId", "abc")));
        assertThrows(InvalidIntegrationRequestException.class,
                () -> adapter.validateConfig(Map.of(
                        "customerId", "1234567890", "unknown", "x")));
        assertThrows(InvalidIntegrationRequestException.class,
                () -> adapter.validateConfig(Map.of(
                        "customerId", "1234567890", "currency", "usd")));
        assertThrows(InvalidIntegrationRequestException.class,
                () -> adapter.validateConfig(Map.of(
                        "customerId", "1234567890", "timezone", "Not/AZone")));
    }

    @Test
    void shouldValidateCredentialPayload() {
        adapter.validateCredentialPayload(
                "OAUTH_TOKEN",
                Map.of("accessToken", "token-value")
        );
        adapter.validateCredentialPayload(
                "OAUTH_TOKEN",
                Map.of(
                        "accessToken", "token-value",
                        "refreshToken", "refresh-value",
                        "tokenType", "Bearer"
                )
        );

        assertThrows(InvalidCredentialPayloadException.class,
                () -> adapter.validateCredentialPayload(
                        "OAUTH_TOKEN", Map.of()));
        assertThrows(InvalidCredentialPayloadException.class,
                () -> adapter.validateCredentialPayload(
                        "OAUTH_TOKEN", Map.of("accessToken", " ")));
        assertThrows(InvalidCredentialPayloadException.class,
                () -> adapter.validateCredentialPayload(
                        "OAUTH_TOKEN",
                        Map.of("accessToken", "t", "unexpected", "x")));
        assertThrows(InvalidCredentialPayloadException.class,
                () -> adapter.validateCredentialPayload(
                        "API_KEY", Map.of("accessToken", "t")));
    }

    @Test
    void testConnectionShouldValidateLocallyWithoutOutboundCalls() {
        ConnectionTestResult ok = adapter.testConnection(context(
                Map.of("customerId", "1234567890"),
                Map.of("accessToken", "token-value")
        ));
        assertTrue(ok.ok());
        assertNull(ok.errorCode());
        assertEquals(0L, ok.latencyMs());

        ConnectionTestResult missingCredential = adapter.testConnection(context(
                Map.of("customerId", "1234567890"),
                null
        ));
        assertFalse(missingCredential.ok());
        assertEquals("CREDENTIAL_NOT_CONFIGURED", missingCredential.errorCode());

        ConnectionTestResult invalidConfig = adapter.testConnection(context(
                Map.of("customerId", "abc"),
                Map.of("accessToken", "token-value")
        ));
        assertFalse(invalidConfig.ok());
        assertEquals("INVALID_CONFIG", invalidConfig.errorCode());

        ConnectionTestResult invalidCredential = adapter.testConnection(context(
                Map.of("customerId", "1234567890"),
                Map.of("accessToken", "")
        ));
        assertFalse(invalidCredential.ok());
        assertEquals("AUTH_FAILED", invalidCredential.errorCode());
    }

    @Test
    void syncShouldReportUnsupportedInPhaseOne() {
        SyncResult result = adapter.sync(
                context(Map.of("customerId", "1234567890"),
                        Map.of("accessToken", "token-value")),
                new IntegrationSyncRequest(UUID.randomUUID(), null, null, null)
        );
        assertEquals(SyncRunStatus.FAILED, result.status());
        assertEquals("UNSUPPORTED", result.errorCode());
    }

    private IntegrationContext context(
            Map<String, Object> config,
            Map<String, Object> oauthToken
    ) {
        Map<String, Map<String, Object>> credentials = oauthToken == null
                ? Map.of()
                : Map.of("OAUTH_TOKEN", oauthToken);
        return new IntegrationContext(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "google_ads",
                null,
                config,
                credentials,
                IntegrationHttpPolicy.defaults(
                        "google_ads",
                        adapter.allowedHosts()
                )
        );
    }
}
