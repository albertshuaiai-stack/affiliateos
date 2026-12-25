package com.affiliateos.backend.identity.application;

import org.junit.jupiter.api.Test;

import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class EmailOutboxEncryptionConfigurationTests {

    private static final String VALID_KEY =
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

    private static final String VALID_VERSION = "test-v1";

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(
                            EmailOutboxEncryptionConfiguration.class
                    );

    @Test
    void shouldCreateEncryptorBeanWithValidConfiguration() {
        contextRunner
                .withPropertyValues(
                        "affiliateos.identity.email-outbox-encryption.key="
                                + VALID_KEY,
                        "affiliateos.identity.email-outbox-encryption.key-version="
                                + VALID_VERSION
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context)
                            .hasSingleBean(EmailOutboxPayloadEncryptor.class);
                    assertThat(context)
                            .hasSingleBean(EmailOutboxEncryptionProperties.class);
                });
    }

    @Test
    void shouldFailWhenEncryptionKeyIsMissing() {
        contextRunner
                .withPropertyValues(
                        "affiliateos.identity.email-outbox-encryption.key-version="
                                + VALID_VERSION
                )
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void shouldFailWhenEncryptionKeyIsBlank() {
        contextRunner
                .withPropertyValues(
                        "affiliateos.identity.email-outbox-encryption.key=",
                        "affiliateos.identity.email-outbox-encryption.key-version="
                                + VALID_VERSION
                )
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void shouldFailWhenEncryptionKeyIsInvalidBase64() {
        contextRunner
                .withPropertyValues(
                        "affiliateos.identity.email-outbox-encryption.key=not-valid-base64!",
                        "affiliateos.identity.email-outbox-encryption.key-version="
                                + VALID_VERSION
                )
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void shouldFailWhenEncryptionKeyDoesNotDecodeTo32Bytes() {
        contextRunner
                .withPropertyValues(
                        "affiliateos.identity.email-outbox-encryption.key="
                                + "AQIDBA==",
                        "affiliateos.identity.email-outbox-encryption.key-version="
                                + VALID_VERSION
                )
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void shouldFailWhenKeyVersionIsMissing() {
        contextRunner
                .withPropertyValues(
                        "affiliateos.identity.email-outbox-encryption.key="
                                + VALID_KEY
                )
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void shouldFailWhenKeyVersionIsBlank() {
        contextRunner
                .withPropertyValues(
                        "affiliateos.identity.email-outbox-encryption.key="
                                + VALID_KEY,
                        "affiliateos.identity.email-outbox-encryption.key-version="
                )
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void shouldFailWhenKeyVersionExceedsDatabaseLimit() {
        contextRunner
                .withPropertyValues(
                        "affiliateos.identity.email-outbox-encryption.key="
                                + VALID_KEY,
                        "affiliateos.identity.email-outbox-encryption.key-version="
                                + "v".repeat(51)
                )
                .run(context -> assertThat(context).hasFailed());
    }
}
