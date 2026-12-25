package com.affiliateos.backend.identity.application;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpClient;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(EmailProviderProperties.class)
public class EmailProviderConfiguration {

    @Bean
    public EmailProvider emailProvider(
            EmailProviderProperties properties
    ) {
        boolean resendEnabled = properties.getResend().isEnabled();

        if (properties.getType() == EmailProviderProperties.Type.MOCK) {
            if (resendEnabled) {
                throw new IllegalStateException(
                        "Resend cannot be enabled when email provider type is MOCK"
                );
            }

            return new MockEmailProvider();
        }

        if (!resendEnabled) {
            throw new IllegalStateException(
                    "Resend provider type requires resend.enabled=true"
            );
        }

        EmailProviderProperties.Resend resend = properties.getResend();

        if (resend.getApiKey().isBlank()) {
            throw new IllegalStateException(
                    "Resend API key must be configured"
            );
        }

        if (resend.getFrom().isBlank()) {
            throw new IllegalStateException(
                    "Resend sender address must be configured"
            );
        }

        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(resend.getConnectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();

        JsonMapper jsonMapper = JsonMapper.builder().build();

        return new ResendEmailProvider(
                httpClient,
                jsonMapper,
                resend.getApiKey(),
                resend.getFrom(),
                resend.getRequestTimeout()
        );
    }
}
