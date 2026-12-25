package com.affiliateos.backend.identity.application;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(EmailOutboxEncryptionProperties.class)
public class EmailOutboxEncryptionConfiguration {

    @Bean
    public EmailOutboxPayloadEncryptor emailOutboxPayloadEncryptor(
            EmailOutboxEncryptionProperties properties
    ) {
        return new EmailOutboxPayloadEncryptor(
                properties.getKey(),
                properties.getKeyVersion()
        );
    }
}
