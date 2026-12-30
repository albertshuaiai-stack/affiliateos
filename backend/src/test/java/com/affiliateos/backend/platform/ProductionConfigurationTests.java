package com.affiliateos.backend.platform;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProductionConfigurationTests {

    private static final String AES_KEY =
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

    private static final String HMAC_KEY =
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

    @TempDir
    Path tempDir;

    @Test
    void shouldLoadProductionProfileAndConfigTreeSecrets() throws Exception {
        Path configTree = createConfigTree();

        writeSecret(
                configTree,
                "affiliateos.identity.email-outbox-encryption.key",
                AES_KEY
        );
        writeSecret(
                configTree,
                "affiliateos.identity.email-outbox-encryption.key-version",
                "production-v1"
        );
        writeSecret(
                configTree,
                "affiliateos.identity.email-verification.resend-rate-limit.hmac-key",
                HMAC_KEY
        );
        writeSecret(
                configTree,
                "affiliateos.identity.email-provider.resend.api-key",
                "test-resend-api-key"
        );

        try (ConfigurableApplicationContext context =
                     startProductionApplication(configTree)) {

            ConfigurableEnvironment environment =
                    (ConfigurableEnvironment) context.getEnvironment();

            assertThat(environment.getActiveProfiles())
                    .contains("production");

            assertThat(environment.getProperty(
                    "spring.datasource.url"
            )).isEqualTo("jdbc:postgresql://production-db:5432/affiliateos");

            assertThat(environment.getProperty(
                    "spring.datasource.username"
            )).isEqualTo("production-user");

            assertThat(environment.getProperty(
                    "spring.datasource.password"
            )).isEqualTo("config-tree-db-password");

            assertThat(environment.getProperty(
                    "spring.data.redis.host"
            )).isEqualTo("production-redis");

            assertThat(environment.getProperty(
                    "spring.data.redis.username"
            )).isEqualTo("affiliateos");

            assertThat(environment.getProperty(
                    "spring.data.redis.port"
            )).isEqualTo("6380");

            assertThat(environment.getProperty(
                    "spring.data.redis.password"
            )).isEqualTo("config-tree-redis-password");

            assertThat(environment.getProperty(
                    "affiliateos.security.jwt.private-key-path"
            )).isEqualTo("/run/secrets/jwt/jwt-private.pem");

            assertThat(environment.getProperty(
                    "affiliateos.security.jwt.public-key-path"
            )).isEqualTo("/run/secrets/jwt/jwt-public.pem");

            assertThat(environment.getProperty(
                    "affiliateos.identity.email-outbox-encryption.key"
            )).isEqualTo(AES_KEY);

            assertThat(environment.getProperty(
                    "affiliateos.identity.email-outbox-encryption.key-version"
            )).isEqualTo("production-v1");

            assertThat(environment.getProperty(
                    "affiliateos.affiliate.credentials-encryption.key"
            )).isEqualTo(AES_KEY);

            assertThat(environment.getProperty(
                    "affiliateos.affiliate.credentials-encryption.key-version"
            )).isEqualTo("production-v1");

            assertThat(environment.getProperty(
                    "affiliateos.identity.email-verification.resend-rate-limit.hmac-key"
            )).isEqualTo(HMAC_KEY);

            assertThat(environment.getProperty(
                    "affiliateos.identity.email-provider.resend.api-key"
            )).isEqualTo("test-resend-api-key");

            assertThat(environment.getProperty(
                    "affiliateos.identity.email-provider.type"
            )).isEqualTo("mock");

            assertThat(environment.getProperty(
                    "affiliateos.identity.email-provider.resend.enabled",
                    Boolean.class
            )).isFalse();

            assertThat(environment.getProperty(
                    "affiliateos.identity.email-outbox.scheduler.enabled",
                    Boolean.class
            )).isFalse();

            assertThat(environment.getProperty(
                    "spring.flyway.enabled",
                    Boolean.class
            )).isFalse();

            assertThat(environment.getProperty(
                    "spring.jpa.hibernate.ddl-auto"
            )).isEqualTo("none");

            assertThat(environment.getProperty(
                    "spring.jpa.open-in-view",
                    Boolean.class
            )).isFalse();
        }
    }

    @Test
    void shouldFailWhenDatabasePasswordSecretIsMissing() throws Exception {
        Path configTree = createConfigTree();
        Files.delete(configTree.resolve("affiliateos.secrets.database-password"));

        try (ConfigurableApplicationContext context =
                     startProductionApplication(configTree)) {

            ConfigurableEnvironment environment =
                    (ConfigurableEnvironment) context.getEnvironment();

            assertThatThrownBy(
                    () -> environment.getProperty("spring.datasource.password")
            ).hasMessageContaining("affiliateos.secrets.database-password");
        }
    }

    @Test
    void shouldFailWhenRedisPasswordSecretIsMissing() throws Exception {
        Path configTree = createConfigTree();
        Files.delete(configTree.resolve("affiliateos.secrets.redis-password"));

        try (ConfigurableApplicationContext context =
                     startProductionApplication(configTree)) {

            ConfigurableEnvironment environment =
                    (ConfigurableEnvironment) context.getEnvironment();

            assertThatThrownBy(
                    () -> environment.getProperty("spring.data.redis.password")
            ).hasMessageContaining("affiliateos.secrets.redis-password");
        }
    }

    @Test
    void shouldFailWhenRequiredConfigTreeDirectoryDoesNotExist() {
        Path missingConfigTree = tempDir.resolve("missing-secrets");

        assertThatThrownBy(
                () -> startProductionApplication(missingConfigTree)
        ).hasStackTraceContaining("configtree:");
    }

    @Test
    void shouldNotUseDevelopmentDefaultsForRequiredProductionProperties()
            throws Exception {

        Path configTree = createConfigTree();

        writeSecret(
                configTree,
                "affiliateos.identity.email-outbox-encryption.key",
                AES_KEY
        );
        writeSecret(
                configTree,
                "affiliateos.identity.email-outbox-encryption.key-version",
                "production-v1"
        );
        writeSecret(
                configTree,
                "affiliateos.identity.email-verification.resend-rate-limit.hmac-key",
                HMAC_KEY
        );

        Map<String, Object> variables = productionEnvironment(configTree);

        variables.remove("SPRING_DATASOURCE_URL");
        variables.remove("SPRING_DATA_REDIS_HOST");
        variables.remove("SPRING_DATA_REDIS_USERNAME");
        variables.remove("AFFILIATEOS_JWT_PRIVATE_KEY_PATH");

        try (ConfigurableApplicationContext context =
                     startProductionApplication(configTree, variables)) {

            ConfigurableEnvironment environment =
                    (ConfigurableEnvironment) context.getEnvironment();

            assertThatThrownBy(
                    () -> environment.getProperty("spring.datasource.url")
            ).hasMessageContaining("SPRING_DATASOURCE_URL");

            assertThatThrownBy(
                    () -> environment.getProperty("spring.data.redis.host")
            ).hasMessageContaining("SPRING_DATA_REDIS_HOST");

            assertThatThrownBy(
                    () -> environment.getProperty("spring.data.redis.username")
            ).hasMessageContaining("SPRING_DATA_REDIS_USERNAME");

            assertThatThrownBy(
                    () -> environment.getProperty(
                            "affiliateos.security.jwt.private-key-path"
                    )
            ).hasMessageContaining("AFFILIATEOS_JWT_PRIVATE_KEY_PATH");
        }
    }

    @Test
    void shouldUseExplicitProductionConfigTreeLocation() throws Exception {
        Path configTree = createConfigTree();

        writeSecret(
                configTree,
                "affiliateos.identity.email-outbox-encryption.key",
                AES_KEY
        );
        writeSecret(
                configTree,
                "affiliateos.identity.email-outbox-encryption.key-version",
                "custom-location-v1"
        );
        writeSecret(
                configTree,
                "affiliateos.identity.email-verification.resend-rate-limit.hmac-key",
                HMAC_KEY
        );

        try (ConfigurableApplicationContext context =
                     startProductionApplication(configTree)) {

            assertThat(context.getEnvironment().getProperty(
                    "affiliateos.identity.email-outbox-encryption.key-version"
            )).isEqualTo("custom-location-v1");
        }
    }

    private Path createConfigTree() throws Exception {
        Path configTree = tempDir.resolve(
                "config-tree-" + System.nanoTime()
        );

        Files.createDirectories(configTree);

        writeSecret(
                configTree,
                "affiliateos.secrets.database-password",
                "config-tree-db-password"
        );
        writeSecret(
                configTree,
                "affiliateos.secrets.redis-password",
                "config-tree-redis-password"
        );
        writeSecret(
                configTree,
                "affiliateos.affiliate.credentials-encryption.key",
                AES_KEY
        );
        writeSecret(
                configTree,
                "affiliateos.affiliate.credentials-encryption.key-version",
                "production-v1"
        );

        return configTree;
    }

    private void writeSecret(
            Path configTree,
            String propertyName,
            String value
    ) throws Exception {
        Files.writeString(
                configTree.resolve(propertyName),
                value
        );
    }

    private ConfigurableApplicationContext startProductionApplication(
            Path configTree
    ) {
        return startProductionApplication(
                configTree,
                productionEnvironment(configTree)
        );
    }

    private ConfigurableApplicationContext startProductionApplication(
            Path configTree,
            Map<String, Object> variables
    ) {
        StandardEnvironment environment = new StandardEnvironment();

        // Prevent the developer machine's real environment from affecting tests.
        environment.getPropertySources().remove(
                StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME
        );

        environment.getPropertySources().addFirst(
                new MapPropertySource(
                        "productionTestEnvironment",
                        new HashMap<>(variables)
                )
        );

        SpringApplication application =
                new SpringApplication(TestConfiguration.class);

        application.setEnvironment(environment);
        application.setWebApplicationType(WebApplicationType.NONE);
        application.setAdditionalProfiles("production");
        application.setRegisterShutdownHook(false);

        return application.run();
    }

    private Map<String, Object> productionEnvironment(Path configTree) {
        Map<String, Object> variables = new HashMap<>();

        variables.put(
                "AFFILIATEOS_CONFIGTREE_LOCATION",
                configTree.toAbsolutePath().toString() + "/"
        );

        variables.put(
                "SPRING_DATASOURCE_URL",
                "jdbc:postgresql://production-db:5432/affiliateos"
        );
        variables.put("SPRING_DATASOURCE_USERNAME", "production-user");
        variables.put("SPRING_DATASOURCE_PASSWORD", "legacy-wrong-db-password");

        variables.put("SPRING_DATA_REDIS_HOST", "production-redis");
        variables.put("SPRING_DATA_REDIS_USERNAME", "affiliateos");
        variables.put("SPRING_DATA_REDIS_PORT", "6380");
        variables.put("SPRING_DATA_REDIS_PASSWORD", "legacy-wrong-redis-password");

        variables.put(
                "AFFILIATEOS_JWT_PRIVATE_KEY_PATH",
                "/run/secrets/jwt/jwt-private.pem"
        );
        variables.put(
                "AFFILIATEOS_JWT_PUBLIC_KEY_PATH",
                "/run/secrets/jwt/jwt-public.pem"
        );

        return variables;
    }

    @Configuration(proxyBeanMethods = false)
    static class TestConfiguration {
    }
}
