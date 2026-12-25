package com.affiliateos.backend.identity.application;

import org.junit.jupiter.api.Test;

import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.core.io.FileSystemResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class EmailProviderYamlConfigurationTests {

    private static final String API_KEY =
            "re_test_yaml_configuration_dummy";

    private static final String SENDER =
            "AffiliateOS <noreply@example.com>";

    private final YamlPropertySourceLoader yamlLoader =
            new YamlPropertySourceLoader();

    private ApplicationContextRunner contextRunner(
            Map<String, Object> environmentVariables
    ) {
        return new ApplicationContextRunner()
                .withUserConfiguration(EmailProviderConfiguration.class)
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

                        // Keep real machine environment variables out of these tests.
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
    void shouldLoadDefaultProviderConfigurationFromMainApplicationYaml() {
        contextRunner(Map.of())
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(EmailProvider.class);
                    assertThat(context).hasSingleBean(MockEmailProvider.class);

                    EmailProviderProperties properties =
                            context.getBean(EmailProviderProperties.class);

                    assertThat(properties.getType())
                            .isEqualTo(EmailProviderProperties.Type.MOCK);

                    assertThat(properties.getResend().isEnabled())
                            .isFalse();

                    assertThat(properties.getResend().getApiKey())
                            .isEmpty();

                    assertThat(properties.getResend().getFrom())
                            .isEmpty();

                    assertThat(properties.getResend().getConnectTimeout())
                            .isEqualTo(Duration.ofSeconds(3));

                    assertThat(properties.getResend().getRequestTimeout())
                            .isEqualTo(Duration.ofSeconds(10));
                });
    }

    @Test
    void shouldApplyEnvironmentVariableOverridesFromMainApplicationYaml() {
        Map<String, Object> variables = new HashMap<>();

        variables.put("AFFILIATEOS_EMAIL_PROVIDER_TYPE", "resend");
        variables.put("AFFILIATEOS_RESEND_ENABLED", "true");
        variables.put("AFFILIATEOS_RESEND_API_KEY", API_KEY);
        variables.put("AFFILIATEOS_RESEND_FROM", SENDER);
        variables.put("AFFILIATEOS_RESEND_CONNECT_TIMEOUT", "5s");
        variables.put("AFFILIATEOS_RESEND_REQUEST_TIMEOUT", "15s");

        contextRunner(variables)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(EmailProvider.class);
                    assertThat(context).hasSingleBean(ResendEmailProvider.class);
                    assertThat(context).doesNotHaveBean(MockEmailProvider.class);

                    EmailProviderProperties properties =
                            context.getBean(EmailProviderProperties.class);

                    assertThat(properties.getType())
                            .isEqualTo(EmailProviderProperties.Type.RESEND);

                    assertThat(properties.getResend().isEnabled())
                            .isTrue();

                    assertThat(properties.getResend().getApiKey())
                            .isEqualTo(API_KEY);

                    assertThat(properties.getResend().getFrom())
                            .isEqualTo(SENDER);

                    assertThat(properties.getResend().getConnectTimeout())
                            .isEqualTo(Duration.ofSeconds(5));

                    assertThat(properties.getResend().getRequestTimeout())
                            .isEqualTo(Duration.ofSeconds(15));
                });
    }
}
