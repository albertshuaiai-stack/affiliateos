package com.affiliateos.backend.identity.application;

import org.junit.jupiter.api.Test;

import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class EmailOutboxRetryConfigurationTests {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(
                            EmailOutboxRetryConfiguration.class
                    );

    @Test
    void shouldCreateRetryPolicyBeanWithDefaultConfiguration() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(EmailOutboxRetryProperties.class);
            assertThat(context).hasSingleBean(EmailOutboxRetryPolicy.class);

            EmailOutboxRetryProperties properties =
                    context.getBean(EmailOutboxRetryProperties.class);

            assertThat(properties.getMaxAttempts()).isEqualTo(5);
            assertThat(properties.getInitialDelay())
                    .isEqualTo(java.time.Duration.ofSeconds(30));
            assertThat(properties.getMaxDelay())
                    .isEqualTo(java.time.Duration.ofHours(1));
        });
    }

    @Test
    void shouldBindCustomRetryConfiguration() {
        contextRunner
                .withPropertyValues(
                        "affiliateos.identity.email-outbox.retry.max-attempts=7",
                        "affiliateos.identity.email-outbox.retry.initial-delay=15s",
                        "affiliateos.identity.email-outbox.retry.max-delay=20m"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();

                    EmailOutboxRetryProperties properties =
                            context.getBean(EmailOutboxRetryProperties.class);

                    assertThat(properties.getMaxAttempts()).isEqualTo(7);
                    assertThat(properties.getInitialDelay())
                            .isEqualTo(java.time.Duration.ofSeconds(15));
                    assertThat(properties.getMaxDelay())
                            .isEqualTo(java.time.Duration.ofMinutes(20));
                });
    }

    @Test
    void shouldAcceptInitialDelayGreaterThanDefaultWhenMaximumDelayIsAlsoConfigured() {
        contextRunner
                .withPropertyValues(
                        "affiliateos.identity.email-outbox.retry.initial-delay=2h",
                        "affiliateos.identity.email-outbox.retry.max-delay=3h"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();

                    EmailOutboxRetryProperties properties =
                            context.getBean(EmailOutboxRetryProperties.class);

                    assertThat(properties.getInitialDelay())
                            .isEqualTo(java.time.Duration.ofHours(2));
                    assertThat(properties.getMaxDelay())
                            .isEqualTo(java.time.Duration.ofHours(3));

                    assertThat(context).hasSingleBean(EmailOutboxRetryPolicy.class);
                });
    }

    @Test
    void shouldRejectInvalidRetryConfiguration() {
        contextRunner
                .withPropertyValues(
                        "affiliateos.identity.email-outbox.retry.max-attempts=0"
                )
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void shouldRejectInitialDelayGreaterThanMaximumDelay() {
        contextRunner
                .withPropertyValues(
                        "affiliateos.identity.email-outbox.retry.initial-delay=2h",
                        "affiliateos.identity.email-outbox.retry.max-delay=1h"
                )
                .run(context -> assertThat(context).hasFailed());
    }
}
