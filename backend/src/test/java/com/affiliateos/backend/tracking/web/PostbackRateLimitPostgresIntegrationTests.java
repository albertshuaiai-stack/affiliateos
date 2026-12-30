package com.affiliateos.backend.tracking.web;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Postback rate limiting (429 + Retry-After), keyed per IP; runs before token auth. */
@SpringBootTest(properties = {
        "management.health.redis.enabled=false",
        "affiliateos.tracking.postback.rate-limit-per-minute=2"
})
@AutoConfigureMockMvc
@Testcontainers
class PostbackRateLimitPostgresIntegrationTests {

    private static final String BASE = "/api/v1/webhooks/affiliate/{networkSlug}/{webhookToken}";
    private static final String BODY = "{\"order_id\":\"R1\",\"status\":\"pending\"}";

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

    private static RequestPostProcessor remoteAddr(String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    @Test
    void shouldThrottleRequestsPerIpAndAllowOtherIps() throws Exception {
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post(BASE, "bonusarrive", "bad-token").with(remoteAddr("10.1.1.1"))
                            .contentType(MediaType.APPLICATION_JSON).content(BODY))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        }
        mockMvc.perform(post(BASE, "bonusarrive", "bad-token").with(remoteAddr("10.1.1.1"))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
        mockMvc.perform(post(BASE, "bonusarrive", "bad-token").with(remoteAddr("10.1.1.1"))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isTooManyRequests());
        // another IP has its own bucket
        mockMvc.perform(post(BASE, "bonusarrive", "bad-token").with(remoteAddr("10.2.2.2"))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
    }
}
