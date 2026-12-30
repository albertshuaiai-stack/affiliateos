package com.affiliateos.backend.tracking.web;

import com.affiliateos.backend.affiliate.domain.NetworkAccount;
import com.affiliateos.backend.affiliate.infrastructure.AffiliateNetworkRepository;
import com.affiliateos.backend.affiliate.infrastructure.NetworkAccountRepository;
import com.affiliateos.backend.platform.security.WebhookSignatureVerifier;
import com.affiliateos.backend.tracking.application.TrackingHashes;
import com.affiliateos.backend.tracking.domain.NetworkAccountWebhook;
import com.affiliateos.backend.tracking.infrastructure.NetworkAccountWebhookRepository;
import com.affiliateos.backend.workspace.domain.Workspace;
import com.affiliateos.backend.workspace.infrastructure.WorkspaceRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Optional HMAC + timestamp replay protection (configured hmac-secret). */
@SpringBootTest(properties = {
        "management.health.redis.enabled=false",
        "affiliateos.tracking.postback.hmac-secret=test-hmac-secret",
        "affiliateos.tracking.postback.hmac-window-seconds=300",
        "affiliateos.tracking.postback.rate-limit-per-minute=1000"
})
@AutoConfigureMockMvc
@Testcontainers
class PostbackHmacPostgresIntegrationTests {

    private static final String SECRET = "test-hmac-secret";
    private static final String BASE = "/api/v1/webhooks/affiliate/{networkSlug}/{webhookToken}";
    private static final String SLUG = "bonusarrive";

    @Container
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:16-alpine")
                    .withDatabaseName("affiliateos_test")
                    .withUsername("affiliateos_test")
                    .withPassword("affiliateos_test")
                    .withInitScript("db/init/create-affiliateos-app-role.sql");

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private WorkspaceRepository workspaceRepository;

    @Autowired
    private AffiliateNetworkRepository networkRepository;

    @Autowired
    private NetworkAccountRepository networkAccountRepository;

    @Autowired
    private NetworkAccountWebhookRepository webhookRepository;

    private record Fixture(Workspace workspace, String token) {
    }

    private Fixture setup() {
        Workspace workspace = workspaceRepository.saveAndFlush(
                new Workspace("Postback HMAC", "hmac-" + UUID.randomUUID()));
        NetworkAccount account = networkAccountRepository.saveAndFlush(NetworkAccount.create(
                workspace.getId(), networkRepository.findByCode("bonusarrive").orElseThrow().getId(),
                "HMAC account", "publisher-" + UUID.randomUUID().toString().substring(0, 8),
                "bonusarrive", "v1", null));
        String token = "hmac-tok-" + UUID.randomUUID();
        webhookRepository.saveAndFlush(NetworkAccountWebhook.create(
                workspace.getId(), account.getId(), TrackingHashes.sha256Hex(token), null, Instant.now()));
        return new Fixture(workspace, token);
    }

    private ResultActions postSigned(String token, String body, String signature, String timestamp) throws Exception {
        var request = post(BASE, SLUG, token).contentType(MediaType.APPLICATION_JSON).content(body);
        if (signature != null) {
            request.header("X-AO-Signature", signature);
        }
        if (timestamp != null) {
            request.header("X-AO-Timestamp", timestamp);
        }
        return mockMvc.perform(request);
    }

    private static String signingBody(String orderId) {
        return "{\"order_id\":\"" + orderId + "\",\"status\":\"pending\","
                + "\"subid\":\"111_1234567890\",\"sub2id\":\"222_Cj0_x\"}";
    }

    @Test
    void shouldVerifyHmacAndReplayWindowAndRecordAuthFailuresWithoutPayload() throws Exception {
        Fixture fixture = setup();
        UUID ws = fixture.workspace().getId();
        long now = Instant.now().getEpochSecond();

        // valid signature
        String body = signingBody("H1");
        String ts = Long.toString(now);
        String signature = WebhookSignatureVerifier.sign(SECRET, Instant.ofEpochSecond(now),
                body.getBytes(StandardCharsets.UTF_8));
        postSigned(fixture.token(), body, signature, ts)
                .andExpect(status().isOk())
                // HMAC class has no attribution fixtures: valid signature -> event accepted, attribution UNMATCHED
                .andExpect(jsonPath("$.status").value("UNMATCHED"));
        assertEquals(0, count("SELECT COUNT(*) FROM webhook_events WHERE workspace_id = ? AND auth_result <> 'OK'", ws));

        // tampered body (signature was for H1, body is H2)
        postSigned(fixture.token(), signingBody("H2"), signature, ts)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        assertEquals(1, count("SELECT COUNT(*) FROM webhook_events WHERE workspace_id = ? AND auth_result = 'BAD_SIGNATURE'", ws));
        assertEquals(0, count("SELECT COUNT(*) FROM webhook_events WHERE workspace_id = ? AND auth_result <> 'OK' AND raw_payload IS NOT NULL", ws));

        // missing signature header
        postSigned(fixture.token(), signingBody("H3"), null, ts)
                .andExpect(status().isUnauthorized());
        // wrong secret
        String wrongSecret = WebhookSignatureVerifier.sign("another-secret", Instant.ofEpochSecond(now),
                signingBody("H4").getBytes(StandardCharsets.UTF_8));
        postSigned(fixture.token(), signingBody("H4"), wrongSecret, ts)
                .andExpect(status().isUnauthorized());
        assertEquals(3, count("SELECT COUNT(*) FROM webhook_events WHERE workspace_id = ? AND auth_result = 'BAD_SIGNATURE'", ws));

        // stale timestamp (360s old, beyond the 300s window with margin for second truncation) -> replay
        long stale = now - 360;
        String staleBody = signingBody("H5");
        String staleSignature = WebhookSignatureVerifier.sign(SECRET, Instant.ofEpochSecond(stale),
                staleBody.getBytes(StandardCharsets.UTF_8));
        postSigned(fixture.token(), staleBody, staleSignature, Long.toString(stale))
                .andExpect(status().isUnauthorized());
        assertEquals(1, count("SELECT COUNT(*) FROM webhook_events WHERE workspace_id = ? AND auth_result = 'REPLAY'", ws));
        assertEquals(0, count("SELECT COUNT(*) FROM webhook_events WHERE workspace_id = ? AND auth_result <> 'OK' AND raw_payload IS NOT NULL", ws));

        // future timestamp beyond the window (360s ahead) -> replay
        long future = now + 360;
        String futureSignature = WebhookSignatureVerifier.sign(SECRET, Instant.ofEpochSecond(future),
                signingBody("H6").getBytes(StandardCharsets.UTF_8));
        postSigned(fixture.token(), signingBody("H6"), futureSignature, Long.toString(future))
                .andExpect(status().isUnauthorized());
        assertEquals(2, count("SELECT COUNT(*) FROM webhook_events WHERE workspace_id = ? AND auth_result = 'REPLAY'", ws));

        // a later legitimate request with the same body as a failed one is NOT blocked by a synthetic failure fingerprint
        Instant freshNow = Instant.now();
        String freshTs = Long.toString(freshNow.getEpochSecond());
        String freshSignature = WebhookSignatureVerifier.sign(SECRET, freshNow,
                signingBody("H2").getBytes(StandardCharsets.UTF_8));
        postSigned(fixture.token(), signingBody("H2"), freshSignature, freshTs)
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value("UNMATCHED"));
        assertEquals(1, count("SELECT COUNT(*) FROM conversions WHERE workspace_id = ? AND external_conversion_id = 'H2'", ws));
    }

    private int count(String sql, Object... args) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }
}
