package com.affiliateos.backend.ai.web;

import com.affiliateos.backend.ai.application.AiInternalAuthService;
import com.affiliateos.backend.ai.application.AiInternalProperties;

import tools.jackson.databind.json.JsonMapper;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * Always-on wiring for the /internal/v1/** guard (P2-2). The HMAC filter is
 * registered unconditionally; when affiliateos.ai.internal.enabled=false it
 * fails closed (404) for every /internal/v1/** request, so the permitAll rule
 * in SecurityConfiguration can never expose a future mapping. The controller,
 * gateway and handlers are only created by the conditional
 * AiInternalConfiguration when the surface is enabled.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AiInternalProperties.class)
public class AiInternalFilterConfiguration {

    @Bean
    public AiInternalAuthService aiInternalAuthService(AiInternalProperties properties, Clock clock) {
        return new AiInternalAuthService(properties, clock);
    }

    @Bean
    public AiInternalHmacFilter aiInternalHmacFilter(
            AiInternalAuthService authService,
            AiInternalProperties properties,
            JsonMapper jsonMapper
    ) {
        return new AiInternalHmacFilter(authService, properties, jsonMapper);
    }
}
