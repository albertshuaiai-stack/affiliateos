package com.affiliateos.backend.identity.application;

import org.junit.jupiter.api.Test;

import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class EmailOutboxSchedulerYamlConfigurationTests {

    private final YamlPropertySourceLoader yamlLoader =
            new YamlPropertySourceLoader();

    private ApplicationContextRunner contextRunner(
            Map<String, Object> environmentVariables
    ) {
        return new ApplicationContextRunner()
                .withUserConfiguration(
                        EmailProviderConfiguration.class,
                        EmailOutboxSchedulerConfiguration.class
                )
                .withBean(
                        EmailOutboxDispatcher.class,
                        () -> mock(EmailOutboxDispatcher.class)
                )
                .withInitializer(context -> {
                    try {
                        List<PropertySource<?>> yamlPropertySources =
                                yamlLoader.load(
                                        "mainApplicationYaml",
                                        new FileSystemResource(
                                                "src/main/resources/application.yaml"
                                        )
                                );

                        yamlPropertySources.forEach(
                                context.getEnvironment()
                                        .getPropertySources()::addLast
                        );

                        context.getEnvironment()
                                .getPropertySources()
                                .remove("systemEnvironment");
                    } catch (IOException exception) {
                        throw new UncheckedIOException(exception);
                    }

                    context.getEnvironment()
                            .getPropertySources()
                            .addFirst(
                                    new SystemEnvironmentPropertySource(
                                            "testEnvironmentVariables",
                                            environmentVariables
                                    )
                            );
                });
    }

    @Test
    void shouldKeepSchedulerDisabledAndMockProviderByDefault() {
        contextRunner(Map.of())
                .run(context -> {
                    assertThat(context).hasNotFailed();

                    assertThat(context)
                            .doesNotHaveBean(EmailOutboxScheduler.class);

                    assertThat(context)
                            .doesNotHaveBean(
                                    EmailOutboxSchedulerProperties.class
                            );

                    assertThat(context)
                            .doesNotHaveBean(
                                    ScheduledAnnotationBeanPostProcessor.class
                            );

                    assertThat(context)
                            .hasSingleBean(MockEmailProvider.class);

                    assertThat(context)
                            .doesNotHaveBean(ResendEmailProvider.class);
                });
    }

    @Test
    void shouldEnableSchedulerFromEnvironmentWithoutChangingProvider()
    {
        contextRunner(Map.of(
                "AFFILIATEOS_EMAIL_OUTBOX_SCHEDULER_ENABLED", "true",
                "AFFILIATEOS_EMAIL_OUTBOX_SCHEDULER_FIXED_DELAY", "15s"
        ))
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
                            .isEqualTo(Duration.ofSeconds(15));

                    assertThat(context)
                            .hasSingleBean(MockEmailProvider.class);

                    assertThat(context)
                            .doesNotHaveBean(ResendEmailProvider.class);
                });
    }
}
