package com.affiliateos.backend.ai.application;

import com.affiliateos.backend.ai.web.AiInternalHmacFilter;

import tools.jackson.databind.json.JsonMapper;

import jakarta.servlet.ServletRequest;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Filter-level guard tests (P2-2): the filter is registered unconditionally and
 * fails closed when the internal surface is disabled; enabled requests must
 * carry a valid signature and the verified body is replayed to the chain.
 */
class AiInternalHmacFilterTests {

    private static final String SECRET = "test-secret-value-0123456789";
    private static final String SERVICE = "affiliateos-java";
    private static final long NOW = 1798700000L;
    private static final String PATH = "/internal/v1/agent-runs/r1/tool-calls";
    private static final String BODY = "{\"callId\":\"c1\",\"toolCode\":\"analytics.get_overview\",\"arguments\":{}}";

    private AiInternalHmacFilter filter(boolean enabled, String secret) {
        AiInternalProperties properties = new AiInternalProperties();
        properties.setEnabled(enabled);
        properties.setHmacSecret(secret);
        properties.setAllowedServiceIds(List.of(SERVICE));
        AiInternalAuthService authService = new AiInternalAuthService(
                properties, Clock.fixed(Instant.ofEpochSecond(NOW), ZoneOffset.UTC));
        return new AiInternalHmacFilter(authService, properties, JsonMapper.builder().build());
    }

    private MockHttpServletRequest signedPost(String nonce) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", PATH);
        request.setContentType("application/json");
        byte[] body = BODY.getBytes(StandardCharsets.UTF_8);
        request.setContent(body);
        String signature = HttpAgentRuntimeClient.sign(
                SECRET, SERVICE, Long.toString(NOW), nonce, "POST", PATH, body);
        request.addHeader("X-AO-Service-Id", SERVICE);
        request.addHeader("X-AO-Timestamp", Long.toString(NOW));
        request.addHeader("X-AO-Nonce", nonce);
        request.addHeader("X-AO-Signature", signature);
        return request;
    }

    @Test
    void disabledSurfaceFailsClosedWith404AndNeverReachesTheChain() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/internal/v1/agents/v1/runtime-spec");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter(false, "").doFilter(request, response, chain);

        assertEquals(404, response.getStatus());
        assertEquals("no-store", response.getHeader("Cache-Control"));
        assertTrue(response.getContentAsString().contains("NOT_FOUND"));
        assertNull(chain.getRequest());
    }

    @Test
    void invalidSignatureIs401AndNeverReachesTheChain() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", PATH);
        request.setContentType("application/json");
        request.setContent(BODY.getBytes(StandardCharsets.UTF_8));
        request.addHeader("X-AO-Service-Id", SERVICE);
        request.addHeader("X-AO-Timestamp", Long.toString(NOW));
        request.addHeader("X-AO-Nonce", "f".repeat(32));
        request.addHeader("X-AO-Signature", "0".repeat(64));
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter(true, SECRET).doFilter(request, response, chain);

        assertEquals(401, response.getStatus());
        assertEquals("no-store", response.getHeader("Cache-Control"));
        assertTrue(response.getContentAsString().contains("INTERNAL_AUTH_FAILED"));
        assertNull(chain.getRequest());
    }

    @Test
    void validSignatureReplaysTheBufferedBodyToTheChain() throws Exception {
        MockHttpServletRequest request = signedPost("a".repeat(32));
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter(true, SECRET).doFilter(request, response, chain);

        assertEquals(200, response.getStatus());
        ServletRequest forwarded = chain.getRequest();
        assertNotNull(forwarded);
        assertEquals(SERVICE, request.getAttribute("ai.internal.serviceId"));
        String replayed = new String(forwarded.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(BODY, replayed);
    }
}
