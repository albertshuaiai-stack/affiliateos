package com.affiliateos.backend.affiliate.application;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AffiliateCredentialEncryptionConfigurationTests {

    private static final String KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

    @Test
    void createsEncryptorFromBoundProperties() {
        AffiliateCredentialEncryptionProperties properties = new AffiliateCredentialEncryptionProperties();
        properties.setKey(KEY);
        properties.setKeyVersion("v1");

        AffiliateCredentialEncryptor encryptor =
                new AffiliateCredentialEncryptionConfiguration().affiliateCredentialEncryptor(properties);

        assertNotNull(encryptor);
        assertEquals("v1", encryptor.getKeyVersion());
    }

    @Test
    void failsFastWhenKeyIsMissing() {
        AffiliateCredentialEncryptionProperties properties = new AffiliateCredentialEncryptionProperties();
        properties.setKeyVersion("v1");

        assertThrows(IllegalArgumentException.class,
                () -> new AffiliateCredentialEncryptionConfiguration().affiliateCredentialEncryptor(properties));
    }

    @Test
    void failsFastWhenKeyVersionIsMissing() {
        AffiliateCredentialEncryptionProperties properties = new AffiliateCredentialEncryptionProperties();
        properties.setKey(KEY);

        assertThrows(IllegalArgumentException.class,
                () -> new AffiliateCredentialEncryptionConfiguration().affiliateCredentialEncryptor(properties));
    }
}
