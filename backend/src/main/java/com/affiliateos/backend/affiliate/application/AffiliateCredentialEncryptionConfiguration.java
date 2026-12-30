package com.affiliateos.backend.affiliate.application;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AffiliateCredentialEncryptionProperties.class)
public class AffiliateCredentialEncryptionConfiguration {

    @Bean
    public AffiliateCredentialEncryptor affiliateCredentialEncryptor(
            AffiliateCredentialEncryptionProperties properties
    ) {
        return new AffiliateCredentialEncryptor(
                properties.getKey(),
                properties.getKeyVersion()
        );
    }
}
