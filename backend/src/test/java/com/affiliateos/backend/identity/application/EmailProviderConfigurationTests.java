package com.affiliateos.backend.identity.application;

import org.junit.jupiter.api.Test;

import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class EmailProviderConfigurationTests {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(
                            EmailProviderConfiguration.class
                    );

    private static final String RESEND_ENABLED =
            "affiliateos.identity.email-provider.resend.enabled=true";

    private static final String RESEND_TYPE =
            "affiliateos.identity.email-provider.type=resend";

    private static final String VALID_API_KEY =
            "affiliateos.identity.email-provider.resend.api-key=re_test_dummy_key";

    private static final String VALID_FROM =
            "affiliateos.identity.email-provider.resend.from=AffiliateOS <noreply@example.com>";

    @Test
    void shouldCreateSingleMockProviderWithDefaultConfiguration() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(EmailProvider.class);
            assertThat(context).hasSingleBean(MockEmailProvider.class);
            assertThat(context).hasSingleBean(EmailProviderProperties.class);
        });
    }

    @Test
    void shouldCreateMockProviderWhenExplicitlyConfigured() {
        contextRunner
                .withPropertyValues(
                        "affiliateos.identity.email-provider.type=mock",
                        "affiliateos.identity.email-provider.resend.enabled=false"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(EmailProvider.class);
                    assertThat(context).hasSingleBean(MockEmailProvider.class);
                });
    }

    @Test
    void shouldRejectResendEnabledWithMockProvider() {
        contextRunner
                .withPropertyValues(
                        "affiliateos.identity.email-provider.type=mock",
                        RESEND_ENABLED
                )
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasStackTraceContaining(
                                    "Resend cannot be enabled"
                            );
                });
    }

    @Test
    void shouldRejectResendProviderWhenDisabled() {
        contextRunner
                .withPropertyValues(RESEND_TYPE)
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasStackTraceContaining(
                                    "requires resend.enabled=true"
                            );
                });
    }

    @Test
    void shouldRejectResendProviderWhenApiKeyIsMissing() {
        contextRunner
                .withPropertyValues(
                        RESEND_TYPE,
                        RESEND_ENABLED,
                        VALID_FROM
                )
                .run(context -> {
                    assertThat(context).hasFailed();
                    Throwable startupFailure = context.getStartupFailure();

                    assertThat(startupFailure)
                            .hasStackTraceContaining(
                                    "Resend API key must be configured"
                            );

                    java.io.StringWriter stackTrace =
                            new java.io.StringWriter();

                    startupFailure.printStackTrace(
                            new java.io.PrintWriter(stackTrace)
                    );

                    assertThat(stackTrace.toString())
                            .doesNotContain("re_test_dummy_key");
                });
    }

    @Test
    void shouldRejectResendProviderWhenSenderAddressIsMissing() {
        contextRunner
                .withPropertyValues(
                        RESEND_TYPE,
                        RESEND_ENABLED,
                        VALID_API_KEY
                )
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasStackTraceContaining(
                                    "Resend sender address must be configured"
                            );
                });
    }

    @Test
    void shouldCreateResendProviderWhenFullyConfigured() {
        contextRunner
                .withPropertyValues(
                        RESEND_TYPE,
                        RESEND_ENABLED,
                        VALID_API_KEY,
                        VALID_FROM
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(EmailProvider.class);
                    assertThat(context).hasSingleBean(ResendEmailProvider.class);
                    assertThat(context).doesNotHaveBean(MockEmailProvider.class);
                });
    }

    @Test
    void shouldRejectUnknownProviderType() {
        contextRunner
                .withPropertyValues(
                        "affiliateos.identity.email-provider.type=unknown"
                )
                .run(context -> assertThat(context).hasFailed());
    }
}
