package com.affiliateos.backend.integration.support;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(IntegrationCredentialEncryptionProperties.class)
public class IntegrationCredentialEncryptionConfiguration {

    @Bean
    public IntegrationCredentialEncryptor integrationCredentialEncryptor(
            IntegrationCredentialEncryptionProperties properties
    ) {
        return new IntegrationCredentialEncryptor(
                properties.getKey(),
                properties.getKeyVersion()
        );
    }
}
