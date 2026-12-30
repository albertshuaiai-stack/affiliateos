package com.affiliateos.backend.affiliate.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "affiliateos.affiliate.credentials-encryption")
public class AffiliateCredentialEncryptionProperties {

    private String key;

    private String keyVersion;

    public String getKey() {
        return key;
    }

    public void setKey(String key) {
        this.key = key;
    }

    public String getKeyVersion() {
        return keyVersion;
    }

    public void setKeyVersion(String keyVersion) {
        this.keyVersion = keyVersion;
    }
}
