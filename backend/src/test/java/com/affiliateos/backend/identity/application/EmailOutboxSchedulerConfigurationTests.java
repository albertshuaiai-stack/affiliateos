package com.affiliateos.backend.identity.application;

import org.junit.jupiter.api.Test;

import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class EmailOutboxSchedulerConfigurationTests {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(
                            EmailOutboxSchedulerConfiguration.class
                    )
                    .withBean(
                            EmailOutboxDispatcher.class,
                            () -> mock(EmailOutboxDispatcher.class)
                    );

    @Test
    void shouldNotEnableSchedulerByDefault() {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context)
                    .doesNotHaveBean(EmailOutboxScheduler.class);
            assertThat(context)
                    .doesNotHaveBean(EmailOutboxSchedulerProperties.class);
            assertThat(context)
                    .doesNotHaveBean(
                            ScheduledAnnotationBeanPostProcessor.class
                    );
        });
    }

    @Test
    void shouldEnableSchedulerWhenExplicitlyConfigured() {
        contextRunner
                .withPropertyValues(
                        "affiliateos.identity.email-outbox.scheduler.enabled=true"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context)
                            .hasSingleBean(EmailOutboxScheduler.class);
                    assertThat(context)
                            .hasSingleBean(EmailOutboxSchedulerProperties.class);
                    assertThat(context)
                            .hasSingleBean(
                                    ScheduledAnnotationBeanPostProcessor.class
                            );

                    EmailOutboxSchedulerProperties properties =
                            context.getBean(
                                    EmailOutboxSchedulerProperties.class
                            );

                    assertThat(properties.getFixedDelay())
                            .isEqualTo(java.time.Duration.ofSeconds(5));
                });
    }

    @Test
    void shouldBindCustomFixedDelayWhenSchedulerIsEnabled() {
        contextRunner
                .withPropertyValues(
                        "affiliateos.identity.email-outbox.scheduler.enabled=true",
                        "affiliateos.identity.email-outbox.scheduler.fixed-delay=15s"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();

                    EmailOutboxSchedulerProperties properties =
                            context.getBean(
                                    EmailOutboxSchedulerProperties.class
                            );

                    assertThat(properties.getFixedDelay())
                            .isEqualTo(java.time.Duration.ofSeconds(15));
                });
    }

    @Test
    void shouldRejectNonPositiveFixedDelayWhenSchedulerIsEnabled() {
        contextRunner
                .withPropertyValues(
                        "affiliateos.identity.email-outbox.scheduler.enabled=true",
                        "affiliateos.identity.email-outbox.scheduler.fixed-delay=0s"
                )
                .run(context -> assertThat(context).hasFailed());
    }
}
